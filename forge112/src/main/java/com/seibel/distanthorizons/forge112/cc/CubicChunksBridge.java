/*
 *    This file is part of the Distant Horizons mod
 *    licensed under the GNU LGPL v3 License.
 *
 *    Copyright (C) 2020 James Seibel
 *
 *    This program is free software: you can redistribute it and/or modify
 *    it under the terms of the GNU Lesser General Public License as published by
 *    the Free Software Foundation, version 3.
 *
 *    This program is distributed in the hope that it will be useful,
 *    but WITHOUT ANY WARRANTY; without even the implied warranty of
 *    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *    GNU Lesser General Public License for more details.
 *
 *    You should have received a copy of the GNU Lesser General Public License
 *    along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.seibel.distanthorizons.forge112.cc;

import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.enums.worldGeneration.EDhApiGeneratorPlan;
import com.seibel.distanthorizons.api.methods.events.abstractEvents.DhApiBeforeApplyShaderRenderEvent;
import com.seibel.distanthorizons.api.methods.events.abstractEvents.DhApiLevelLoadEvent;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiCancelableEventParam;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiRenderParam;
import com.seibel.distanthorizons.api.interfaces.override.rendering.IDhApiFramebuffer;
import com.seibel.distanthorizons.api.interfaces.override.rendering.IDhApiShaderProgram;
import com.seibel.distanthorizons.common.util.ProxyUtil;
import com.seibel.distanthorizons.coreapi.DependencyInjection.OverrideInjector;
import com.seibel.distanthorizons.core.config.Config;
import com.seibel.distanthorizons.common.wrappers.world.WorldHeightOverride;
import com.seibel.distanthorizons.core.api.internal.SharedApi;
import com.seibel.distanthorizons.core.pos.DhChunkPos;
import com.seibel.distanthorizons.core.wrapperInterfaces.world.ILevelWrapper;
import com.seibel.distanthorizons.forge112.MixinFlags;
import com.seibel.distanthorizons.forge112.OptifineCompat;
import io.github.opencubicchunks.cubicchunks.api.world.CubeEvent;
import io.github.opencubicchunks.cubicchunks.api.world.IColumn;
import io.github.opencubicchunks.cubicchunks.api.world.ICube;
import io.github.opencubicchunks.cubicchunks.api.world.ICubeProviderServer;
import io.github.opencubicchunks.cubicchunks.api.world.ICubicWorld;
import io.github.opencubicchunks.cubicchunks.api.world.ICubicWorldServer;
import io.github.opencubicchunks.cubicchunks.api.worldgen.ICubeGenerator;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Feeds CubicChunks columns into Distant Horizons on the client side.
 *
 * Singleplayer is handled by {@code ForgeServerProxy} (see
 * {@code pushCubicChunksColumn}), which has direct access to the integrated
 * server's cubes. This class is the client-only fallback used when connected to
 * a dedicated server, where vanilla chunk data is never sent for CC cubes.
 *
 * Cube events are used when they fire, but CC doesn't guarantee that on the
 * client, so nearby loaded columns are also polled each tick.
 *
 * This class may only be loaded when CubicChunks is present - every reference to
 * the CC API inside it would otherwise throw a {@link NoClassDefFoundError}.
 */
public final class CubicChunksBridge
{
	private static final Logger LOGGER = LogManager.getLogger("DistantHorizons-CC");
	/** CC's shared placeholder for columns whose async generation isn't ready */
	private static final String EMPTY_COLUMN_CLASS = "io.github.opencubicchunks.cubicchunks.core.server.EmptyColumn";
	/** push from raw cubes has no snow; generator covers all detail levels */
	private static boolean PUSH_ENABLED = false;
	private static volatile java.lang.reflect.Method surfaceHeightMethod = null;
	private static volatile java.lang.reflect.Method groundHeightMethod = null;
	/** diagnostics for on-demand cube generation during DH world gen */
	private static int forcedCubeLogged = 0;
	private static long forcedCubeCalls = 0;
	private static int forcedCubeErrors = 0;
	private static long preparedColumns = 0;
	private static long prepareNotReady = 0;
	private static long prepareFailures = 0;
	private static int diagHeightLogged = 0;
	private static int pushPosLogged = 0;
	
	/** columns that received at least one cube and therefore need to be re-sent to DH */
	private static final Set<DhChunkPos> DIRTY_COLUMNS = ConcurrentHashMap.newKeySet();
	
	/** last time a column was pushed to DH, used to throttle the polling scan */
	private static final Map<Long, Long> LAST_PUSHED = new HashMap<>();
	/** detail-0 segments whose 4x4 chunks have already been pre-loaded for DH */
	private static final Set<Long> PRELOADED_SEGMENTS = ConcurrentHashMap.newKeySet();
	
	/** how many chunks around the player should be polled */
	private static final int SCAN_RADIUS = 16;
	/** how many columns are examined per tick */
	private static final int COLUMNS_PER_TICK = 32;
	/** max amount of DH chunk updates per tick (LOD building is not free) */
	private static final int MAX_UPDATES_PER_TICK = 8;
	/** a column is re-sent at most every X milliseconds */
	private static final long REFRESH_MS = 5000L;
	
	private static World lastWorld = null;
	private static int scanCursor = 0;
	private static boolean firstColumnLogged = false;
	private static long tickCounter = 0;
	
	// diagnostics, flushed every 100 ticks
	private static int diagScanned = 0;
	private static int diagFoundColumn = 0;
	private static int diagPushed = 0;
	private static boolean diagWorldTypeLogged = false;
	
	
	private CubicChunksBridge() { }
	
	
	public static void init()
	{
		if (MixinFlags.cubicChunksBridgeEnabled)
		{
			return;
		}
		
		MixinFlags.cubicChunksBridgeEnabled = true;
		MixinFlags.cubicChunksLoaded = true;
		
		// Optifine shader support is handled by the gbuffer apply pass in LodRenderer.
		
		// The generator plan is switched to SURFACE_ONLY per level in
		// TerraWorldGenBindingEvent: DH's 1.12.2 initializer forces
		// supportsSurfaceGeneration=false and CHUNKS_ONLY once the mod is
		// initialized, i.e. after this method runs.
		
		// CubicChunks levels are infinitely tall; clamp them to a window DH can encode.
		WorldHeightOverride.MIN_HEIGHT = (level, fallback) ->
		{
			if (!(level instanceof World) || !(((World) level) instanceof ICubicWorld))
			{
				return fallback;
			}
			return CcHeightRange.get((World) level)[0];
		};
		WorldHeightOverride.MAX_HEIGHT = (level, fallback) ->
		{
			if (!(level instanceof World) || !(((World) level) instanceof ICubicWorld))
			{
				return fallback;
			}
			return CcHeightRange.get((World) level)[1];
		};
		
		// DH's distant world generation loads chunks through the integrated server.
		// In a CC world the vanilla chunk is only a shell (the blocks live in cubes),
		// so point DH at the CC aware wrapper while it is generating.
		com.seibel.distanthorizons.common.wrappers.chunk.ChunkWrapper.CUSTOM_FACTORY = (chunk, level) ->
		{
			// Even a column without loaded cubes must stay on the CC wrapper:
			// falling back to the vanilla wrapper reads the empty 0..255 chunk
			// shell, whose top block at y=256 produces a zero height data point.
			IColumn column = (IColumn) chunk;
			
			// Far columns outside CC's view distance have no cubes, so DH would
			// read pure air and store an all-height air column (renders as a
			// wall / nothing). Generate the surface cube on demand, but only
			// when Terra++'s elevation is already cached (see forceSurfaceCube)
			// so the server thread never blocks on a network request.
			World mcWorld = null;
			if (level instanceof com.seibel.distanthorizons.common.wrappers.world.ServerLevelWrapper)
			{
				mcWorld = ((com.seibel.distanthorizons.common.wrappers.world.ServerLevelWrapper) level).getWrappedMcObject();
			}
			// Never generate on the shared EmptyColumn placeholder: its
			// coordinates are always 0,0, so cubes would be created at the
			// wrong position and the real column stays empty. The wrapper is
			// flagged unusable and DH skips/retries that position instead.
			if (mcWorld != null
					&& !EMPTY_COLUMN_CLASS.equals(column.getClass().getName()))
			{
				preloadSegment(column.getX(), column.getZ(), mcWorld);
				if (!hasCubeInHeightWindow(column, mcWorld))
				{
					forceSurfaceCube(column, mcWorld);
				}
			}
			
			return new CcChunkWrapper((Chunk) chunk, level);
		};
		
		// Let world generation skip CC wrappers whose column data isn't ready
		// instead of persisting an air column that DH never regenerates.
		com.seibel.distanthorizons.common.wrappers.chunk.ChunkWrapper.DATA_USABLE_CHECK =
				(wrapper) -> !(wrapper instanceof CcChunkWrapper) || ((CcChunkWrapper) wrapper).dataUsable;
		
		// Bind the CC-aware generator. It uses Terra++ elevation data when that
		// mod is installed and plain loaded cubes otherwise.
		try
		{
			DhApi.events.bind(DhApiLevelLoadEvent.class, new TerraWorldGenBindingEvent());
			LOGGER.info("[DH-CC] LOD generator registered (Terra++="
					+ net.minecraftforge.fml.common.Loader.isModLoaded("terraplusplus") + ").");
		}
		catch (Throwable e)
		{
			LOGGER.warn("[DH-CC] failed to register LOD generator: " + e);
		}
		
		MinecraftForge.EVENT_BUS.register(CubicChunksBridge.class);
		LOGGER.info("[DH-CC] CubicChunks bridge registered.");
	}
	
	/**
	 * F9 is kept as an informational key only. Changing generatorPlan at
	 * runtime throws inside DH's config event handler on 1.12.2 and - worse -
	 * can leave the world gen queue disabled. Edit generatorPlan in
	 * DistantHorizons.toml with the game closed instead.
	 */
	public static void toggleDhLoading()
	{
		String msg = "[DH-CC] Edit generatorPlan in DistantHorizons.toml to change DH world loading (restart required).";
		LOGGER.info(msg);
		if (Minecraft.getMinecraft().player != null)
		{
			Minecraft.getMinecraft().player.sendMessage(new TextComponentString(msg));
		}
	}
	
	
	@SubscribeEvent
	public static void onCubeLoad(CubeEvent.Load event)
	{
		ICube cube = event.getCube();
		if (cube == null)
		{
			return;
		}
		
		// cube X/Z == chunk X/Z
		DIRTY_COLUMNS.add(new DhChunkPos(cube.getX(), cube.getZ()));
	}
	
	
	@SubscribeEvent
	public static void onClientTick(TickEvent.ClientTickEvent event)
	{
		if (event.phase != TickEvent.Phase.END)
		{
			return;
		}
		
		Minecraft mc = Minecraft.getMinecraft();
		World world = mc.world;
		if (world == null)
		{
			DIRTY_COLUMNS.clear();
			LAST_PUSHED.clear();
			lastWorld = null;
			return;
		}
		
		// the Terra++ generator covers every detail level, so there is nothing
		// to push; skipping the scan also avoids needless cube generation
		if (!PUSH_ENABLED)
		{
			return;
		}
		
		if (world != lastWorld)
		{
			DIRTY_COLUMNS.clear();
			LAST_PUSHED.clear();
			lastWorld = world;
			firstColumnLogged = false;
			diagWorldTypeLogged = false;
			scanCursor = 0;
		}
		
		ICubicWorld cubicWorld = getCubicWorld(world);
		if (cubicWorld == null || mc.player == null)
		{
			if (!diagWorldTypeLogged)
			{
				diagWorldTypeLogged = true;
				LOGGER.warn("[DH-CC] client world is NOT a CubicChunks world (class " + world.getClass().getName()
						+ "), polling disabled. player=" + (mc.player != null));
			}
			return;
		}
		
		ILevelWrapper levelWrapper = ProxyUtil.getLevelWrapper(world);
		if (levelWrapper == null)
		{
			return;
		}
		
		EntityPlayer player = mc.player;
		int playerChunkX = ((int) Math.floor(player.posX)) >> 4;
		int playerChunkZ = ((int) Math.floor(player.posZ)) >> 4;
		
		// The height window is anchored inside CcHeightRange.get(); it only
		// locks in once the player is really standing in CubicChunks terrain.
		
		tickCounter++;
		int updates = 0;
		
		// 1. columns reported by cube events
		java.util.Iterator<DhChunkPos> iterator = DIRTY_COLUMNS.iterator();
		while (iterator.hasNext() && updates < MAX_UPDATES_PER_TICK)
		{
			DhChunkPos pos = iterator.next();
			iterator.remove();
			if (pushColumn(cubicWorld, levelWrapper, pos.getX(), pos.getZ()))
			{
				updates++;
			}
		}
		
		// 2. polling fallback for clients connected to a dedicated server
		int side = (SCAN_RADIUS * 2) + 1;
		int total = side * side;
		long now = System.currentTimeMillis();
		
		int scanned = 0;
		while (scanned < COLUMNS_PER_TICK && updates < MAX_UPDATES_PER_TICK)
		{
			int index = (scanCursor + scanned) % total;
			scanned++;
			diagScanned++;
			
			int chunkX = playerChunkX + ((index % side) - SCAN_RADIUS);
			int chunkZ = playerChunkZ + ((index / side) - SCAN_RADIUS);
			
			long key = (((long) chunkX) << 32) ^ (chunkZ & 0xFFFFFFFFL);
			Long lastPushed = LAST_PUSHED.get(key);
			if (lastPushed != null && (now - lastPushed) < REFRESH_MS)
			{
				continue;
			}
			
			if (pushColumn(cubicWorld, levelWrapper, chunkX, chunkZ))
			{
				updates++;
			}
		}
		scanCursor = (scanCursor + COLUMNS_PER_TICK) % total;
		
		if (updates > 0)
		{
			diagPushed += updates;
		}
		
		if (tickCounter % 100 == 0)
		{
			LOGGER.info("[DH-CC] stats: scanned=" + diagScanned + " colFound=" + diagFoundColumn
					+ " pushed=" + diagPushed + " dirty=" + DIRTY_COLUMNS.size()
					+ " playerChunk=" + playerChunkX + "," + playerChunkZ + " playerY=" + ((int) Math.floor(player.posY))
					+ " window=" + CcHeightRange.get(world)[0] + ".." + CcHeightRange.get(world)[1]);
			diagScanned = 0;
			diagFoundColumn = 0;
			diagPushed = 0;
		}
	}
	
	/** returns null when the world isn't CC enabled, instead of throwing */
	private static ICubicWorld getCubicWorld(World world)
	{
		try
		{
			return (ICubicWorld) world;
		}
		catch (ClassCastException e)
		{
			return null;
		}
	}
	
	/** true when the column already has a non-empty cube inside the fixed window */
	private static boolean hasCubeInHeightWindow(IColumn column, World world)
	{
		int[] window = CcHeightRange.get(world);
		try
		{
			for (ICube cube : column.getLoadedCubes())
			{
				if (cube == null || cube.isEmpty())
				{
					continue;
				}
				int minY = cube.getCoords().getMinBlockY();
				int maxY = cube.getCoords().getMaxBlockY();
				if (maxY >= window[0] && minY < window[1])
				{
					return true;
				}
			}
		}
		catch (Throwable ignored) { }
		return false;
	}
	
	/**
	 * A detail-0 data source covers 4x4 chunks. DH requests those chunks one by
	 * one, and the first ones arrive before CC has generated their columns,
	 * which leaves permanent holes. When DH touches any chunk of a segment,
	 * generate the surface cubes of all 16 chunks first (READY-gated, non
	 * blocking) so every later request finds real data.
	 */
	private static void preloadSegment(int chunkX, int chunkZ, World world)
	{
		int baseX = chunkX & ~3;
		int baseZ = chunkZ & ~3;
		long key = (((long) baseX) << 32) ^ (baseZ & 0xFFFFFFFFL);
		if (!PRELOADED_SEGMENTS.add(key))
		{
			return;
		}
		
		for (int dx = 0; dx < 4; dx++)
		{
			for (int dz = 0; dz < 4; dz++)
			{
				if (baseX + dx == chunkX && baseZ + dz == chunkZ)
				{
					continue;
				}
				try
				{
					Chunk neighbour = world.getChunk(baseX + dx, baseZ + dz);
					if (neighbour == null || neighbour.getClass().getName().contains("EmptyColumn"))
					{
						continue;
					}
					IColumn neighbourColumn = (IColumn) neighbour;
					if (!hasCubeInHeightWindow(neighbourColumn, world))
					{
						forceSurfaceCube(neighbourColumn, world);
					}
				}
				catch (Throwable ignored) { }
			}
		}
	}
	
	/**
	 * DH's distant world generation only receives empty columns for positions
	 * outside CubicChunks' own view distance, so it would store a column of air
	 * as LOD data. Force CC to actually generate the cube containing the surface
	 * before DH reads the column.
	 */
	private static void forceSurfaceCube(IColumn column, World world)
	{
		// getCubeNow() has to run on the server thread, otherwise CC blocks
		// waiting on a task that only the server thread can execute.
		if (!"Server thread".equals(Thread.currentThread().getName()))
		{
			return;
		}
		
		try
		{
			ICubeProviderServer provider = ((ICubicWorldServer) world).getCubeCache();
			if (provider == null)
			{
				return;
			}
			
			// CC's provider returns an empty cube while the column has no data
			// at all (its isEmpty() check), which is exactly the case for the
			// far columns DH asks for. Let Terra++ fill the column from its
			// cached elevation first. The READY poll guarantees the network
			// future is complete, so nothing blocks the server thread here.
			ICubeGenerator generator = ((ICubicWorldServer) world).getCubeGenerator();
			if (generator != null
					&& "net.buildtheearth.terraplusplus.generator.EarthGenerator".equals(generator.getClass().getName())
					&& column.getClass().getName().indexOf("EmptyColumn") < 0)
			{
				if (generator.pollAsyncColumnGenerator(column.getX(), column.getZ())
						== ICubeGenerator.GeneratorReadyState.READY)
				{
					try
					{
						generator.generateColumn((Chunk) column);
						preparedColumns++;
					}
					catch (Throwable e)
					{
						prepareFailures++;
						if (prepareFailures <= 3)
						{
							LOGGER.warn("[DH-CC] generateColumn failed at column "
									+ column.getX() + "," + column.getZ() + ": " + e);
						}
					}
				}
				else
				{
					prepareNotReady++;
				}
			}
			
			int surface = getSurfaceHeight(column, world);
			int cubeY = surface >> 4;
			
			provider.getCubeNow(column.getX(), cubeY, column.getZ(), ICubeProviderServer.Requirement.GENERATE);
			provider.getCubeNow(column.getX(), cubeY - 1, column.getZ(), ICubeProviderServer.Requirement.GENERATE);
			
			forcedCubeCalls++;
			if (forcedCubeCalls % 200 == 0)
			{
				LOGGER.info("[DH-CC] forced cube calls=" + forcedCubeCalls + " errors=" + forcedCubeErrors
						+ " prepared=" + preparedColumns + " notReady=" + prepareNotReady + " prepFail=" + prepareFailures);
			}
			if (forcedCubeLogged < 3)
			{
				forcedCubeLogged++;
				LOGGER.info("[DH-CC] forced surface cube at column " + column.getX() + "," + column.getZ()
						+ " surface=" + surface + " cubeY=" + cubeY
						+ " cubes=" + column.getLoadedCubes().size());
			}
		}
		catch (Throwable e)
		{
			forcedCubeErrors++;
			if (forcedCubeErrors <= 3)
			{
				LOGGER.warn("[DH-CC] forced cube generation failed at column "
						+ column.getX() + "," + column.getZ() + ": " + e);
			}
		}
	}
	
	/** the vanilla height map of an empty CC column isn't usable */
	private static int getSurfaceHeight(IColumn column, World world)
	{
		int[] window = CcHeightRange.get(world);
		int minValid = window[0];
		int maxValid = window[1];
		
		int height = column.getHeightValue(8, 8);
		if (height > minValid && height < maxValid)
		{
			return height;
		}
		
		Integer terraHeight = getTerraSurfaceHeight(world, column.getX(), column.getZ());
		if (terraHeight != null && terraHeight > minValid && terraHeight < maxValid)
		{
			return terraHeight;
		}
		
		// fall back to the player's actual Y when standing on real terrain
		try
		{
			for (Object obj : world.playerEntities)
			{
				if (obj instanceof net.minecraft.entity.player.EntityPlayer)
				{
					int y = (int) ((net.minecraft.entity.player.EntityPlayer) obj).posY;
					if (y > minValid && y < maxValid)
					{
						return y;
					}
				}
			}
		}
		catch (Throwable ignored) { }
		// No player to sample: use the middle of this world's height window.
		return (window[0] + window[1]) / 2;
	}
	
	/**
	 * Terra++ caches the elevation data per chunk next to its cube generator.
	 * Reflection is used because the forge112 module doesn't depend on Terra++.
	 */
	private static Integer getTerraSurfaceHeight(World world, int chunkX, int chunkZ)
	{
		try
		{
			Object generator = ((ICubicWorldServer) world).getCubeGenerator();
			if (generator == null
					|| !"net.buildtheearth.terraplusplus.generator.EarthGenerator".equals(generator.getClass().getName()))
			{
				return null;
			}
			
			java.lang.reflect.Field cacheField = generator.getClass().getField("cache");
			@SuppressWarnings("unchecked")
			com.google.common.cache.LoadingCache<ChunkPos, Object> cache =
					(com.google.common.cache.LoadingCache<ChunkPos, Object>) cacheField.get(generator);
			
			// Never block on the elevation cache: a single missing tile would
			// stall the server thread for seconds and collapse DH gen speed.
			ChunkPos chunkPos = new ChunkPos(chunkX, chunkZ);
			Object future = cache.getIfPresent(chunkPos);
			if (!(future instanceof java.util.concurrent.CompletableFuture))
			{
				return null;
			}
			
			java.util.concurrent.CompletableFuture<?> completableFuture = (java.util.concurrent.CompletableFuture<?>) future;
			if (!completableFuture.isDone() || completableFuture.isCompletedExceptionally())
			{
				return null;
			}
			Object data = completableFuture.getNow(null);
			if (data == null)
			{
				return null;
			}
			
			java.lang.reflect.Method surfaceHeight = data.getClass().getMethod("surfaceHeight", int.class, int.class);
			return (Integer) surfaceHeight.invoke(data, 8, 8);
		}
		catch (Throwable ignored)
		{
			return null;
		}
	}
	
	/** @return true if the column was actually sent to DH */
	private static boolean pushColumn(ICubicWorld cubicWorld, ILevelWrapper levelWrapper, int chunkX, int chunkZ)
	{
		Chunk column;
		try
		{
			column = cubicWorld.getCubeCache().getLoadedColumn(chunkX, chunkZ);
		}
		catch (Exception e)
		{
			return false;
		}
		
		if (column == null || !((IColumn) column).hasLoadedCubes())
		{
			return false;
		}
		// Pushing a column with no cube inside the DH height window writes an
		// EMPTY generation step for its whole 16x16 chunk. Those empty columns
		// show up just outside the vanilla render distance (the rest of the
		// 64x64 data source is still unloaded) and DH never renders them.
		// Skip them here; world gen (with its neighbour fill) handles those.
		if (!hasCubeInHeightWindow((IColumn) column, column.getWorld()))
		{
			return false;
		}
		diagFoundColumn++;
		if (pushPosLogged < 20)
		{
			pushPosLogged++;
			LOGGER.info("[DH-CC] push pos=" + chunkX + "," + chunkZ
					+ " rel=" + (chunkX & 3) + "," + (chunkZ & 3));
		}
		
		long key = (((long) chunkX) << 32) ^ (chunkZ & 0xFFFFFFFFL);
		LAST_PUSHED.put(key, System.currentTimeMillis());
		
		if (!firstColumnLogged)
		{
			firstColumnLogged = true;
			int[] range = CcHeightRange.get(column.getWorld());
			LOGGER.info("[DH-CC] Pushing first CubicChunks column [" + chunkX + "," + chunkZ + "]"
					+ " (height window " + range[0] + ".." + range[1] + ")"
					+ " cubes=" + ((IColumn) column).getLoadedCubes().size());
		}
		
		// The Terra++ generator already covers every detail level with
		// snow-capped LODs. Push data from raw cubes has no snow (population
		// is skipped) and would overwrite it, so keep it disabled by default.
		if (PUSH_ENABLED)
		{
			SharedApi.INSTANCE.applyChunkUpdate(new CcChunkWrapper(column, levelWrapper), levelWrapper, true);
		}
		return true;
	}
	
}
