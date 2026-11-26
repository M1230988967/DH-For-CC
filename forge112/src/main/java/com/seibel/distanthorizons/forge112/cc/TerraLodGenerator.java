package com.seibel.distanthorizons.forge112.cc;

import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.enums.EDhApiDetailLevel;
import com.seibel.distanthorizons.api.enums.worldGeneration.EDhApiDistantGeneratorMode;
import com.seibel.distanthorizons.api.enums.worldGeneration.EDhApiWorldGeneratorReturnType;
import com.seibel.distanthorizons.api.enums.worldGeneration.EDhApiWorldGenerationStep;
import com.seibel.distanthorizons.api.interfaces.block.IDhApiBiomeWrapper;
import com.seibel.distanthorizons.api.interfaces.block.IDhApiBlockStateWrapper;
import com.seibel.distanthorizons.api.interfaces.override.worldGenerator.IDhApiWorldGenerator;
import com.seibel.distanthorizons.api.interfaces.world.IDhApiLevelWrapper;
import com.seibel.distanthorizons.api.objects.data.DhApiTerrainDataPoint;
import com.seibel.distanthorizons.api.objects.data.IDhApiFullDataSource;
import com.seibel.distanthorizons.common.wrappers.block.BlockStateWrapper;
import com.seibel.distanthorizons.common.wrappers.world.ServerLevelWrapper;
import com.seibel.distanthorizons.core.logging.DhLogger;
import com.seibel.distanthorizons.core.logging.DhLoggerBuilder;
import com.seibel.distanthorizons.core.wrapperInterfaces.world.ILevelWrapper;
import io.github.opencubicchunks.cubicchunks.api.util.CubePos;
import io.github.opencubicchunks.cubicchunks.api.world.ICube;
import io.github.opencubicchunks.cubicchunks.api.world.ICubeProviderServer;
import io.github.opencubicchunks.cubicchunks.api.world.ICubicWorld;
import io.github.opencubicchunks.cubicchunks.api.world.ICubicWorldServer;
import io.github.opencubicchunks.cubicchunks.api.world.IColumn;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.biome.Biome;
import net.minecraftforge.fml.common.Loader;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;

/**
 * DH world generator for CubicChunks + Terra++ that reads the cached
 * elevation data directly. No cube generation and no chunk loading are needed,
 * so LODs can be built for arbitrary far positions without holes.
 */
public class TerraLodGenerator implements IDhApiWorldGenerator
{
	private static final DhLogger LOGGER = new DhLoggerBuilder().build();
	
	/**
	 * Cached temperature accessors. The runtime MC classes are obfuscated, so
	 * looking the method up per column used to throw a NoSuchMethodException
	 * for every one of the ~4000 columns in a detail-0 data source.
	 */
	private static Class<?> cachedTemperatureClass;
	private static java.lang.reflect.Method cachedTemperatureMethod;
	private static java.lang.reflect.Method cachedTemperaturePosMethod;
	private static final BlockPos TEMPERATURE_POS = new BlockPos(0, 0, 0);
	
	/** Shared block wrappers; built once per generator instead of once per data source. */
	private IDhApiBlockStateWrapper stoneWrapper;
	private IDhApiBlockStateWrapper waterWrapper;
	private IDhApiBlockStateWrapper snowLayerWrapper;
	
	/** cached reflection handles (method/field lookups are surprisingly hot here) */
	private static Class<?> cachedDataClass;
	private static DataMethods cachedDataMethods;
	private static java.lang.reflect.Method pollAsyncColumnGeneratorMethod;
	private static java.lang.reflect.Field terraCacheField;
	
	private static final class DataMethods
	{
		java.lang.reflect.Method surface, ground, water, block, biome;
		
		DataMethods(Class<?> clazz)
		{
			try
			{
				surface = clazz.getMethod("surfaceHeight", int.class, int.class);
				ground = clazz.getMethod("groundHeight", int.class, int.class);
				water = clazz.getMethod("waterHeight", int.class, int.class);
				block = clazz.getMethod("surfaceBlock", int.class, int.class);
				biome = clazz.getMethod("biome", int.class, int.class);
			}
			catch (Throwable e)
			{
				surface = ground = water = block = biome = null;
			}
		}
	}
	
	private final IDhApiLevelWrapper levelWrapper;
	private final World world;
	
	public TerraLodGenerator(IDhApiLevelWrapper levelWrapper)
	{
		this.levelWrapper = levelWrapper;
		World found = null;
		if (levelWrapper instanceof ServerLevelWrapper)
		{
			found = ((ServerLevelWrapper) levelWrapper).getWrappedMcObject();
		}
		this.world = found;
	}
	
	private static final ThreadLocal<Map<Long, ICube>> CUBE_CACHE = ThreadLocal.withInitial(HashMap::new);
	/** per-thread cache of per-chunk data sources, cleared for each detail-0 request */
	private static final ThreadLocal<Map<Long, Object>> CHUNK_DATA_CACHE = ThreadLocal.withInitial(HashMap::new);
	
	/**
	 * Plain CubicChunks worlds have no Terra++ elevation cache. This source reads
	 * only already-loaded cubes, so generation never blocks or forces cube loads.
	 * The public method names mirror Terra++'s data object so the reflection
	 * based data-point builder below works unchanged.
	 */
	private static final class CcColumnData
	{
		private static final int UNSET = Integer.MIN_VALUE;
		private final World mcWorld;
		private final ICubicWorld ccWorld;
		private final IColumn column;
		private final int baseX, baseZ, minY, maxY;
		private final int[][] surfaceCache = new int[16][16];
		
		CcColumnData(int chunkX, int chunkZ, World world, int[] window)
		{
			this.baseX = chunkX << 4;
			this.baseZ = chunkZ << 4;
			this.minY = window[0];
			this.maxY = window[1] - 1;
			ICubicWorld foundCc = null;
			IColumn foundColumn = null;
			try
			{
				if (world instanceof ICubicWorld)
				{
					foundCc = (ICubicWorld) world;
					net.minecraft.world.chunk.Chunk raw = foundCc.getCubeCache().getLoadedColumn(chunkX, chunkZ);
					if (raw instanceof IColumn) foundColumn = (IColumn) raw;
				}
			}
			catch (Throwable ignored) { }
			this.mcWorld = world;
			this.ccWorld = foundCc;
			this.column = foundColumn;
			for (int[] row : surfaceCache) java.util.Arrays.fill(row, UNSET);
		}
		
		public int surfaceHeight(int x, int z)
		{
			int lx = x & 15, lz = z & 15;
			int cached = surfaceCache[lx][lz];
			if (cached != UNSET) return cached;
			int result = minY;
			try
			{
				if (ccWorld != null)
				{
					BlockPos top = ccWorld.findTopBlock(new BlockPos(baseX + x, minY, baseZ + z),
							minY, maxY, ICubicWorld.SurfaceType.SOLID);
					if (top != null) result = top.getY() + 1;
				}
			}
			catch (Throwable ignored) { }
			surfaceCache[lx][lz] = result;
			return result;
		}
		
		public int groundHeight(int x, int z) { return Math.max(minY, surfaceHeight(x, z) - 6); }
		public int waterHeight(int x, int z) { return surfaceHeight(x, z); }
		
		public net.minecraft.block.state.IBlockState surfaceBlock(int x, int z)
		{
			try
			{
				if (column == null) return null;
				int h = surfaceHeight(x, z) - 1;
				ICube cube = column.getLoadedCube(h >> 4);
				if (cube != null && !cube.isEmpty()) return cube.getBlockState(x, h & 15, z);
			}
			catch (Throwable ignored) { }
			return null;
		}
		
		public int biome(int x, int z)
		{
			try
			{
				if (mcWorld == null) return 0;
				Biome b = mcWorld.getBiome(new BlockPos(baseX + x, minY, baseZ + z));
				return b == null ? 0 : Biome.getIdForBiome(b);
			}
			catch (Throwable e) { return 0; }
		}
	}
	
	@Override public byte getSmallestDataDetailLevel() { return (byte) EDhApiDetailLevel.BLOCK.detailLevel; }
	/** Only generate detail 0; DH itself averages children into coarser parent levels. */
	@Override public byte getLargestDataDetailLevel() { return (byte) EDhApiDetailLevel.BLOCK.detailLevel; }
	@Override public EDhApiWorldGeneratorReturnType getReturnType() { return EDhApiWorldGeneratorReturnType.API_DATA_SOURCES; }
	@Override public boolean runApiValidation() { return false; }
	@Override public void preGeneratorTaskStart() { }
	@Override public void close() { }
	
	@Override
	public CompletableFuture<Void> generateLod(
		int chunkPosMinX, int chunkPosMinZ, int posX, int posZ, byte detailLevel,
		IDhApiFullDataSource pooledFullDataSource, EDhApiDistantGeneratorMode generatorMode,
		ExecutorService worldGeneratorThreadPool, Consumer<IDhApiFullDataSource> resultConsumer)
	{
		return CompletableFuture.runAsync(() ->
				generateInternal(chunkPosMinX, chunkPosMinZ, detailLevel, pooledFullDataSource, resultConsumer),
				worldGeneratorThreadPool);
	}
	
	private void generateInternal(int chunkPosMinX, int chunkPosMinZ, byte detailLevel,
		IDhApiFullDataSource pooled, Consumer<IDhApiFullDataSource> resultConsumer)
	{
		if (detailLevel != 0 || world == null)
		{
			resultConsumer.accept(pooled);
			return;
		}
		
		try
		{
			int[] window = CcHeightRange.get(world);
			int TOP_Y = window[1] - 16;
			int BOTTOM_Y = window[0];
			Map<Long, Object> dataCache = CHUNK_DATA_CACHE.get();
			dataCache.clear();
			Object data = getCachedData(chunkPosMinX, chunkPosMinZ, dataCache);
			if (data == null)
			{
				resultConsumer.accept(pooled);
				return;
			}
			
			Class<?> dataClass = data.getClass();
			DataMethods methods = (dataClass == cachedDataClass && cachedDataMethods != null)
					? cachedDataMethods : new DataMethods(dataClass);
			if (methods.surface == null)
			{
				resultConsumer.accept(pooled);
				return;
			}
			cachedDataClass = dataClass;
			cachedDataMethods = methods;
			java.lang.reflect.Method surfaceMethod = methods.surface;
			java.lang.reflect.Method groundMethod = methods.ground;
			java.lang.reflect.Method waterMethod = methods.water;
			java.lang.reflect.Method blockMethod = methods.block;
			java.lang.reflect.Method biomeMethod = methods.biome;
			
			// API data points are relative to the level's minimum height.
			int minY = levelWrapper.getMinHeight();
			
			ILevelWrapper dhLevel = (ILevelWrapper) levelWrapper;
			IDhApiBlockStateWrapper air = DhApi.Delayed.wrapperFactory.getAirBlockStateWrapper();
			if (this.stoneWrapper == null)
			{
				this.stoneWrapper = BlockStateWrapper.fromBlockState(Blocks.STONE.getDefaultState(), dhLevel);
			}
			if (this.waterWrapper == null)
			{
				this.waterWrapper = BlockStateWrapper.fromBlockState(Blocks.WATER.getDefaultState(), dhLevel);
			}
			if (this.snowLayerWrapper == null)
			{
				// 1.12.2: SNOW is the full cube, SNOW_LAYER is the 1-layer block that
				// DH drops and tints onto the solid block below (white top).
				this.snowLayerWrapper = BlockStateWrapper.fromBlockState(Blocks.SNOW_LAYER.getDefaultState(), dhLevel);
			}
			final IDhApiBlockStateWrapper stone = this.stoneWrapper;
			final IDhApiBlockStateWrapper waterBlock = this.waterWrapper;
			final IDhApiBlockStateWrapper snowLayerBlock = this.snowLayerWrapper;
			
			int width = pooled.getWidthInDataColumns();
			List<DhApiTerrainDataPoint> column = new ArrayList<>();
			ICubeProviderServer cubeProvider = (world instanceof ICubicWorldServer)
					? ((ICubicWorldServer) world).getCubeCache() : null;
			Map<Long, ICube> cubeCache = CUBE_CACHE.get();
			cubeCache.clear();
			Biome lastBiome = null;
			IDhApiBiomeWrapper lastBiomeWrapper = null;
			float lastBiomeTemperature = 0.5F;
			int[] cubeY = new int[1];
			
			for (int relX = 0; relX < width; relX++)
			{
				for (int relZ = 0; relZ < width; relZ++)
				{
					// At detail N each data column covers 2^N blocks. The renderer uses
					// one square column per chunk beyond ~64 chunks, which is far cheaper
					// than drawing every block separately.
					int scale = 1 << detailLevel;
					int absX = chunkPosMinX * 16 + relX * scale;
					int absZ = chunkPosMinZ * 16 + relZ * scale;
					int blockX = absX & 15;
					int blockZ = absZ & 15;
					int chunkX = absX >> 4;
					int chunkZ = absZ >> 4;
					Object chunkData = (chunkX == chunkPosMinX && chunkZ == chunkPosMinZ)
							? data : getCachedData(chunkX, chunkZ, dataCache);
					if (chunkData == null)
					{
						// A detail-0 data source spans 4x4 chunks. When a neighbour's
						// Terra++ elevation isn't cached yet we used to skip the whole
						// 16x16 column, leaving holes in the coarse LOD (zoom-in filled
						// them because the cache had caught up). Reuse the primary chunk
						// data instead so the column stays continuous.
						chunkData = data;
					}
					
					int surface = (Integer) surfaceMethod.invoke(chunkData, blockX, blockZ);
					int ground = (Integer) groundMethod.invoke(chunkData, blockX, blockZ);
					int water = (Integer) waterMethod.invoke(chunkData, blockX, blockZ);
					IBlockState surfaceBlockState = (IBlockState) blockMethod.invoke(chunkData, blockX, blockZ);
					IBlockState cubeBlockState = getCubeSurfaceBlock(chunkX, chunkZ, blockX, surface, blockZ, cubeProvider, cubeCache, cubeY);
					IBlockState chosenBlock = surfaceBlockState != null ? surfaceBlockState : cubeBlockState;
					int surfaceTop = (water <= surface && surfaceBlockState == null && cubeBlockState != null)
							? Math.max(surface, cubeY[0]) : surface;
					int biomeId = (Integer) biomeMethod.invoke(chunkData, blockX, blockZ);
					Biome biome = Biome.getBiome(biomeId);
					// The biome is nearly always the same across a whole data source;
					// only resolve the temperature when it actually changes.
					float temperature;
					if (biome != null && biome == lastBiome)
					{
						temperature = lastBiomeTemperature;
					}
					else
					{
						temperature = biome == null ? 99F : biomeTemperature(biome);
						lastBiomeTemperature = temperature;
					}

					// Far-away columns have no loaded CC cube and Terra++ has no cached
					// surface block, so use the biome temperature to place a snow layer.
					// DH will drop it and tint the solid block below white.
					boolean coldFallback = cubeBlockState == null && surfaceBlockState == null
							&& water <= surface && temperature <= 0.15F;
					if (coldFallback)
					{
						surfaceTop = surface + 1;
					}
					
					IDhApiBlockStateWrapper surfaceBlock = coldFallback
							? snowLayerBlock
							: (chosenBlock == null
								? stone : BlockStateWrapper.fromBlockState(chosenBlock, dhLevel));
					IDhApiBiomeWrapper biomeWrapper;
					if (biome == lastBiome)
					{
						biomeWrapper = lastBiomeWrapper;
					}
					else
					{
						biomeWrapper = getBiomeWrapper(biome);
						lastBiome = biome;
						lastBiomeWrapper = biomeWrapper;
					}
					if (biomeWrapper == null)
					{
						// Never skip a column: an empty column renders as a sky-blue
						// vertical hole. Fall back to the last known wrapper, or air.
						biomeWrapper = lastBiomeWrapper != null ? lastBiomeWrapper
								: DhApi.Delayed.wrapperFactory.getBiomeWrapper("minecraft:plains", levelWrapper);
						if (biomeWrapper == null) continue;
					}
					
					column.clear();
					// Clamp all heights into the DH window. Terra++ occasionally returns
					// sentinel values (e.g. Integer.MAX_VALUE) for waterHeight on dry
					// columns; treating those as a real surface used to clamp `top` to
					// TOP_Y, after which the air segment covered the entire window and
					// the column rendered as a sky-blue hole.
					if (water < BOTTOM_Y || water > TOP_Y) water = surface;
					if (surface < BOTTOM_Y) surface = BOTTOM_Y + 1;
					if (surface > TOP_Y - 2) surface = TOP_Y - 2;
					if (ground < BOTTOM_Y) ground = BOTTOM_Y + 1;
					if (ground > surface) ground = surface;
					
					int surfaceTopClamped = surfaceTop;
					if (surfaceTopClamped < BOTTOM_Y + 1) surfaceTopClamped = BOTTOM_Y + 1;
					if (surfaceTopClamped > TOP_Y - 1) surfaceTopClamped = TOP_Y - 1;
					
					int top = Math.max(surfaceTopClamped, water);
					if (top > TOP_Y - 1) top = TOP_Y - 1;
					int bottom = Math.max(BOTTOM_Y + 1, ground - 16);
					
					// Air only exists above the surface. Never write an air segment that
					// starts at the window bottom (that used to blank out the column).
					int airBottom = top + 1;
					if (airBottom < TOP_Y)
					{
						column.add(DhApiTerrainDataPoint.create((byte) 0, 0, 15,
								airBottom - minY, TOP_Y - minY, air, biomeWrapper));
					}
					if (water > surface && water <= TOP_Y - 1)
					{
						column.add(DhApiTerrainDataPoint.create((byte) 0, 0, 15,
								surface + 1 - minY, water + 1 - minY, waterBlock, biomeWrapper));
					}
					
					// Always keep a solid segment underneath the top block. DH drops
					// non-colliding blocks (snow layers, paths, plants) and tints this
					// segment instead; without it the whole LOD column would be empty.
					int groundTop = Math.max(Math.min(ground, surface), surfaceTopClamped);
					if (groundTop > surfaceTopClamped) groundTop = surfaceTopClamped;
					column.add(DhApiTerrainDataPoint.create((byte) 0, 0, 15,
							groundTop - minY, surfaceTopClamped + 1 - minY, surfaceBlock, biomeWrapper));
					if (bottom < groundTop)
					{
						column.add(DhApiTerrainDataPoint.create((byte) 0, 0, 15,
								bottom - minY, groundTop - minY, stone, biomeWrapper));
					}
					
					pooled.setApiDataPointColumn(relX, relZ, EDhApiWorldGenerationStep.FEATURES, column);
				}
			}
		}
		catch (Throwable e)
		{
			LOGGER.warn("Terra LOD generation failed: " + e);
		}
		
		resultConsumer.accept(pooled);
	}
	
	private static float biomeTemperature(Biome biome)
	{
		if (biome == null)
		{
			return 0.5F;
		}
		
		try
		{
			Class<?> biomeClass = biome.getClass();
			if (biomeClass != cachedTemperatureClass)
			{
				cachedTemperatureClass = biomeClass;
				cachedTemperatureMethod = null;
				cachedTemperaturePosMethod = null;
				// Runtime MC classes are obfuscated; try the MCP name first,
				// then the SRG name.
				String[] noArgNames = { "getTemperature", "func_76728_a" };
				String[] posArgNames = { "getTemperature", "func_180626_a" };
				for (String name : noArgNames)
				{
					try
					{
						cachedTemperatureMethod = biomeClass.getMethod(name);
						break;
					}
					catch (Throwable ignored) { }
				}
				if (cachedTemperatureMethod == null)
				{
					for (String name : posArgNames)
					{
						try
						{
							cachedTemperaturePosMethod = biomeClass.getMethod(name, BlockPos.class);
							break;
						}
						catch (Throwable ignored) { }
					}
				}
			}
			
			if (cachedTemperatureMethod != null)
			{
				return (Float) cachedTemperatureMethod.invoke(biome);
			}
			if (cachedTemperaturePosMethod != null)
			{
				return (Float) cachedTemperaturePosMethod.invoke(biome, TEMPERATURE_POS);
			}
		}
		catch (Throwable ignored) { }
		return 0.5F;
	}
	
	private static int biomeFailLogged = 0;
	
	private IDhApiBiomeWrapper getBiomeWrapper(Biome biome)
	{
		try
		{
			if (biome != null)
			{
				net.minecraft.util.ResourceLocation name = Biome.REGISTRY.getNameForObject(biome);
				if (name != null)
				{
					IDhApiBiomeWrapper wrapper = DhApi.Delayed.wrapperFactory.getBiomeWrapper(name.toString(), levelWrapper);
					if (wrapper != null) return wrapper;
				}
			}
		}
		catch (Throwable e)
		{
			if (biomeFailLogged < 3)
			{
				biomeFailLogged++;
				LOGGER.warn("[DH-CC] biome wrapper failed for " + (biome == null ? "null biome" : biome.getBiomeName()) + ": " + e);
			}
		}
		// A missing biome wrapper used to skip the entire data column, leaving
		// vertical sky-blue holes in the far LOD. Use DH's standard plains
		// wrapper as a neutral fallback so the column is always written.
		try
		{
			return DhApi.Delayed.wrapperFactory.getBiomeWrapper("minecraft:plains", levelWrapper);
		}
		catch (Throwable e)
		{
			return null;
		}
	}
	
	private Object getGenerator()
	{
		if (world == null || !(world instanceof ICubicWorldServer))
		{
			return null;
		}
		return ((ICubicWorldServer) world).getCubeGenerator();
	}
	
	/**
	 * Terra++'s elevation cache has no block states, so read the already loaded
	 * CubicChunks cube around the surface. The topmost non-air state is what DH
	 * needs for its native "incomplete block" handling (snow layers, paths, etc).
	 */
	private IBlockState getCubeSurfaceBlock(int chunkX, int chunkZ, int blockX, int surface, int blockZ,
		ICubeProviderServer provider, Map<Long, ICube> cubeCache, int[] foundY)
	{
		foundY[0] = surface;
		if (provider == null)
		{
			return null;
		}
		
		for (int y = surface + 2; y >= surface; y--)
		{
			try
			{
				// blockX/blockZ are chunk-local; CC cube coordinates need absolute blocks
				int absX = chunkX * 16 + blockX;
				int absZ = chunkZ * 16 + blockZ;
				long key = (((long) chunkX) << 24) ^ (((long) chunkZ) << 8) ^ (y & 0xFFL);
				ICube cube = cubeCache.get(key);
				if (cube == null)
				{
					cube = provider.getLoadedCube(new CubePos(absX >> 4, y >> 4, absZ >> 4));
					cubeCache.put(key, cube);
				}
				if (cube == null || cube.isEmpty())
				{
					continue;
				}
				IBlockState state = cube.getBlockState(absX & 15, y & 15, absZ & 15);
				if (state != null && state.getBlock() != Blocks.AIR)
				{
					foundY[0] = y;
					return state;
				}
			}
			catch (Throwable ignored) { }
		}
		return null;
	}
	
	private Object getCachedData(int chunkX, int chunkZ, Map<Long, Object> dataCache)
	{
		long key = (((long) chunkX) << 32) ^ (chunkZ & 0xFFFFFFFFL);
		Object cached = dataCache.get(key);
		if (cached != null) return cached;
		Object result = Loader.isModLoaded("terraplusplus")
				? getTerraData(chunkX, chunkZ)
				: new CcColumnData(chunkX, chunkZ, world, CcHeightRange.get(world));
		dataCache.put(key, result);
		return result;
	}
	
	/** Terra++'s elevation cache holds both heights and surface blocks. */
	private Object getTerraData(int chunkX, int chunkZ)
	{
		try
		{
			if (world == null || !(world instanceof ICubicWorldServer))
			{
				return null;
			}
			Object generator = ((ICubicWorldServer) world).getCubeGenerator();
			if (generator == null
					|| !"net.buildtheearth.terraplusplus.generator.EarthGenerator".equals(generator.getClass().getName()))
			{
				return null;
			}
			if (pollAsyncColumnGeneratorMethod == null)
			{
				pollAsyncColumnGeneratorMethod = generator.getClass().getMethod("pollAsyncColumnGenerator", int.class, int.class);
				pollAsyncColumnGeneratorMethod.setAccessible(true);
			}
			if (terraCacheField == null)
			{
				terraCacheField = generator.getClass().getField("cache");
				terraCacheField.setAccessible(true);
			}
			@SuppressWarnings("unchecked")
			com.google.common.cache.LoadingCache<ChunkPos, Object> cache =
					(com.google.common.cache.LoadingCache<ChunkPos, Object>) terraCacheField.get(generator);
			ChunkPos pos = new ChunkPos(chunkX, chunkZ);
			
			// Most columns are already cached; don't queue a new generation or block.
			Object cached = cache.getIfPresent(pos);
			if (cached instanceof CompletableFuture && ((CompletableFuture<?>) cached).isDone())
			{
				return ((CompletableFuture<?>) cached).get();
			}
			
			// Trigger Terra++'s async column pipeline so the cached data also
			// contains surface blocks (snow), not just raw elevations.
			try
			{
				pollAsyncColumnGeneratorMethod.invoke(generator, chunkX, chunkZ);
			}
			catch (Throwable ignored) { }
			
			Object future = cache.getIfPresent(pos);
			if (future == null)
			{
				future = cache.getUnchecked(pos);
			}
			if (!(future instanceof CompletableFuture))
			{
				return null;
			}
			CompletableFuture<?> cf = (CompletableFuture<?>) future;
			return cf.get(2, java.util.concurrent.TimeUnit.SECONDS);
		}
		catch (Throwable e)
		{
			return null;
		}
	}
}
