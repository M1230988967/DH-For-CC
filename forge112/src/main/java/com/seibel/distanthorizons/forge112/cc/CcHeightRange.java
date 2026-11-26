package com.seibel.distanthorizons.forge112.cc;

import io.github.opencubicchunks.cubicchunks.api.world.IColumn;
import io.github.opencubicchunks.cubicchunks.api.world.ICube;
import io.github.opencubicchunks.cubicchunks.api.world.ICubicWorld;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraftforge.fml.common.Loader;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * CubicChunks worlds are effectively infinite vertically (default
 * -1073741824 .. 1073741824), but Distant Horizons needs a fixed range.
 *
 * DH stores a data point's min Y and height as unsigned 16 bit values and
 * rejects anything where {@code relativeMinY + height} reaches
 * {@code MAX_WORLD_Y_SIZE} (65535), so the window has to stay below that. An
 * all-air column produces one run spanning the whole window, which makes this
 * the binding limit rather than the terrain height itself.
 *
 * The window is a single JVM wide value: the client world, the integrated
 * server world and DH's world gen threads must all agree on it, otherwise the
 * stored LOD data ends up offset by thousands of blocks.
 *
 * The anchor is the player's own Y. It is only cached once the column under
 * the player really contains CubicChunks terrain, because while logging in the
 * server briefly reports the player at a spawn height (y=64 in Terra++), which
 * is thousands of blocks below the real surface.
 */
public final class CcHeightRange
{
	private static final Logger LOGGER = LogManager.getLogger("DistantHorizons-CC");
	
	/** Narrowed from 65520 to 16320: Terra++ terrain lives around y=8500, so
	 *  the old full CC window forced DH to encode/render ~4x too many vertical
	 *  slices. Must stay < 65535 and 16-aligned. */
	private static final int SPAN = 16320;
	/**
	 * Fixed window for this world. A dynamic anchor drifts whenever the player
	 * stands somewhere else, and DH data is stored relative to this value, so
	 * a drifting window shifts the whole LOD world between sessions.
	 *
	 * The height must stay strictly below DH's
	 * {@code RenderDataPointUtil.MAX_WORLD_Y_SIZE} (65535), because DH validates
	 * {@code relativeMinY + height}. The top 16 blocks are left out on purpose:
	 * with a full 65535 span the highest block lands on relative 65535 and every
	 * single column fails with "y+depth [65536] is higher than the maximum".
	 */
	/** Terra++ worlds generate tall terrain around y=8500 and need this window. */
	private static final int[] TERRA_WINDOW = { 64, 64 + SPAN };
	/** Computed once: plain CubicChunks worlds use the generator's real height range. */
	private static volatile int[] activeWindow = null;
	/** a column with a non empty cube above this is real CC terrain, not a vanilla stub */
	private static final int VANILLA_BUILD_LIMIT = 512;
	/** how far the player may be from its column's cubes and still count as "inside" them */
	private static final int PLAYER_TOLERANCE = 512;
	
	
	/** null until a trusted anchor has been found */
	private static volatile int[] ANCHORED = null;
	private static volatile boolean diskChecked = false;
	private static volatile int loggedCandidateY = Integer.MIN_VALUE;
	
	
	private CcHeightRange() { }
	
	
	/** @return {inclusiveMinY, exclusiveMaxY} */
	public static int[] get(World world)
	{
		int[] window = activeWindow;
		if (window == null)
		{
			synchronized (CcHeightRange.class)
			{
				window = activeWindow;
				if (window == null)
				{
					window = computeWindow(world);
					activeWindow = window;
					LOGGER.info("[DH-CC] height window resolved to " + window[0] + ".." + window[1]
							+ " (Terra++=" + Loader.isModLoaded("terraplusplus") + ")");
				}
			}
		}
		return window;
	}

	/**
	 * Terra++ has its own tall elevation window. Without it we follow the CC
	 * world generator's advertised range, clamped to a span DH can encode.
	 */
	private static int[] computeWindow(World world)
	{
		if (Loader.isModLoaded("terraplusplus"))
		{
			return TERRA_WINDOW;
		}
		try
		{
			if (world instanceof ICubicWorld)
			{
				ICubicWorld cubic = (ICubicWorld) world;
				int min = cubic.getMinGenerationHeight();
				int max = cubic.getMaxGenerationHeight();
				int span = max - min;
				if (span > 0)
				{
					// keep the span small enough for DH's 16-bit relative-Y encoding
					if (span > SPAN) span = SPAN;
					span &= ~15;
					if (span >= 16) return new int[] { min, min + span };
				}
			}
		}
		catch (Throwable e)
		{
			LOGGER.warn("[DH-CC] could not query CC height range: " + e);
		}
		return TERRA_WINDOW;
	}
	
	/** Legacy dynamic anchoring, no longer used (kept for reference). */
	private static int[] legacyDynamicWindow(World world)
	{
		int[] anchored = ANCHORED;
		if (anchored != null)
		{
			return anchored;
		}
		
		// A previously stored window wins: LOD data in the database is relative
		// to this value, so changing it between sessions shifts the whole world.
		if (world != null && !diskChecked)
		{
			loadFromDisk(world);
			anchored = ANCHORED;
			if (anchored != null)
			{
				return anchored;
			}
		}
		
		// DH's world gen threads run on the integrated server and ask for the
		// range before the first client tick. Look at every player we can see
		// and take the highest one: the login time spawn position is always
		// far below the real surface in CubicChunks worlds.
		EntityPlayer best = null;
		int bestY = Integer.MIN_VALUE;
		String source = "none";
		
		if (world != null)
		{
			try
			{
				for (EntityPlayer player : world.playerEntities)
				{
					if (player == null)
					{
						continue;
					}
					int y = (int) Math.floor(player.posY);
					if (y > bestY)
					{
						bestY = y;
						best = player;
						source = "level";
					}
				}
			}
			catch (Throwable ignored) { }
		}
		
		try
		{
			EntityPlayer player = Minecraft.getMinecraft().player;
			if (player != null)
			{
				int y = (int) Math.floor(player.posY);
				if (y > bestY)
				{
					bestY = y;
					best = player;
					source = "client";
				}
			}
		}
		catch (Throwable ignored) { }
		
		if (best == null)
		{
			return windowAround(0);
		}
		
		// only trust a height that is actually backed by CubicChunks terrain
		int[] cubes = cubeRangeAround(best);
		boolean trusted = cubes != null
				&& cubes[1] > VANILLA_BUILD_LIMIT
				&& bestY >= cubes[0] - PLAYER_TOLERANCE
				&& bestY <= cubes[1] + PLAYER_TOLERANCE;
		
		if (trusted)
		{
			ANCHORED = windowAround(bestY);
			saveToDisk(best.world, ANCHORED);
			LOGGER.info("[DH-CC] anchored height window " + ANCHORED[0] + ".." + ANCHORED[1]
					+ " at player y=" + bestY + " (" + source
					+ ", cubes " + cubes[0] + ".." + cubes[1] + ")");
			return ANCHORED;
		}
		
		if (loggedCandidateY != bestY)
		{
			loggedCandidateY = bestY;
			LOGGER.info("[DH-CC] height window candidate y=" + bestY + " (" + source
					+ (cubes == null ? ", no cubes yet" : ", cubes " + cubes[0] + ".." + cubes[1])
					+ ") - not cached yet");
		}
		
		// provisional window, deliberately not cached
		return windowAround(bestY);
	}
	
	
	/** @return {minBlockY, maxBlockY} of the non empty cubes under the player, or null */
	private static int[] cubeRangeAround(EntityPlayer player)
	{
		try
		{
			World world = player.world;
			if (!(world instanceof ICubicWorld))
			{
				return null;
			}
			
			int chunkX = ((int) Math.floor(player.posX)) >> 4;
			int chunkZ = ((int) Math.floor(player.posZ)) >> 4;
			Chunk column = ((ICubicWorld) world).getCubeCache().getLoadedColumn(chunkX, chunkZ);
			if (!(column instanceof IColumn) || !((IColumn) column).hasLoadedCubes())
			{
				return null;
			}
			
			int minY = Integer.MAX_VALUE;
			int maxY = Integer.MIN_VALUE;
			for (ICube cube : ((IColumn) column).getLoadedCubes())
			{
				if (cube == null || cube.isEmpty())
				{
					continue;
				}
				minY = Math.min(minY, cube.getCoords().getMinBlockY());
				maxY = Math.max(maxY, cube.getCoords().getMaxBlockY());
			}
			
			return (minY == Integer.MAX_VALUE) ? null : new int[] { minY, maxY };
		}
		catch (Throwable ignored)
		{
			return null;
		}
	}
	
	
	/** per-world, per-dimension file so the window can never drift between sessions */
	private static File windowFile(World world)
	{
		if (world == null)
		{
			return null;
		}
		
		File dir = null;
		try
		{
			// ISaveHandler#getWorldDirectory differs across mappings, use reflection
			Object handler = world.getSaveHandler();
			Object found = handler.getClass().getMethod("getWorldDirectory").invoke(handler);
			if (found instanceof File)
			{
				dir = (File) found;
			}
		}
		catch (Throwable ignored) { }
		
		if (dir == null)
		{
			try
			{
				// Minecraft.mcDataDir has different names in different mappings;
				// reflection keeps this bridge mapping independent.
				Object info = world.getWorldInfo();
				String name = (String) info.getClass().getMethod("getWorldName").invoke(info);
				dir = new File(new File("saves"), name);
			}
			catch (Throwable ignored) { }
		}
		
		if (dir == null)
		{
			return null;
		}
		
		int dim = 0;
		try { dim = world.provider.getDimension(); } catch (Throwable ignored) { }
		return new File(dir, "dhcc_window_" + dim + ".txt");
	}
	
	
	private static void loadFromDisk(World world)
	{
		diskChecked = true;
		try
		{
			File file = windowFile(world);
			if (file == null || !file.isFile())
			{
				return;
			}
			String[] parts = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).trim().split(" ");
			int min = Integer.parseInt(parts[0]);
			int max = Integer.parseInt(parts[1]);
			if (max - min == SPAN && (min & 15) == 0)
			{
				ANCHORED = new int[] { min, max };
				LOGGER.info("[DH-CC] restored height window " + min + ".." + max + " from " + file.getName());
			}
		}
		catch (Throwable ignored) { }
	}
	
	
	private static void saveToDisk(World world, int[] range)
	{
		try
		{
			File file = windowFile(world);
			if (file == null)
			{
				return;
			}
			File parent = file.getParentFile();
			if (parent != null)
			{
				parent.mkdirs();
			}
			Files.write(file.toPath(), (range[0] + " " + range[1]).getBytes(StandardCharsets.UTF_8));
			LOGGER.info("[DH-CC] saved height window " + range[0] + ".." + range[1] + " to " + file.getName());
		}
		catch (Throwable ignored) { }
	}
	
	
	private static int[] windowAround(int centerY)
	{
		long base = (long) centerY - (SPAN / 2L);
		base &= ~15L; // keep it aligned to the 16 block cube grid
		return new int[] { (int) base, (int) base + SPAN };
	}
	
}
