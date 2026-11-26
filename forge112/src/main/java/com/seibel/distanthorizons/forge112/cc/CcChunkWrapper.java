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

import com.seibel.distanthorizons.common.wrappers.block.BlockStateWrapper;
import com.seibel.distanthorizons.common.wrappers.chunk.ChunkWrapper;
import com.seibel.distanthorizons.core.wrapperInterfaces.block.IBlockStateWrapper;
import com.seibel.distanthorizons.core.wrapperInterfaces.misc.IMutableBlockPosWrapper;
import com.seibel.distanthorizons.core.wrapperInterfaces.world.ILevelWrapper;
import io.github.opencubicchunks.cubicchunks.api.util.CubePos;
import io.github.opencubicchunks.cubicchunks.api.world.IColumn;
import io.github.opencubicchunks.cubicchunks.api.world.ICube;
import io.github.opencubicchunks.cubicchunks.api.world.ICubeProvider;
import io.github.opencubicchunks.cubicchunks.api.world.ICubicWorld;
import net.minecraft.block.state.IBlockState;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * CubicChunks aware version of {@link ChunkWrapper}.
 *
 * The vanilla {@link Chunk} that CubicChunks exposes for a column is only a
 * stub: it holds biomes/tile entities but no block data. All block lookups
 * therefore go through {@link ICubeProvider} / {@link ICube} instead, and the
 * build height is taken from the cubic world so that 8000+ block tall terrain
 * (Terra++) is supported.
 */
public class CcChunkWrapper extends ChunkWrapper
{
	private static final Logger LOGGER = LogManager.getLogger("DistantHorizons-CC");
	private static int diagHeightMapLogged = 0;
	/** CC's low vanilla shell is not part of Terra++ terrain */
	private static final int VANILLA_SHELL_TOP = 512;
	
	private final ICubicWorld cubicWorld;
	private final ICubeProvider cubeProvider;
	private final ILevelWrapper levelWrapper;
	/** {inclusiveMinY, exclusiveMaxY} clamped to what DH's data format supports */
	private final int[] heightRange;
	
	private int minNonEmptyHeight = Integer.MIN_VALUE;
	private int maxNonEmptyHeight = Integer.MIN_VALUE;
	
	/** false for CC's shared "column not ready" placeholder (parked at 0,0) */
	public final boolean dataUsable;
	
	
	public CcChunkWrapper(Chunk column, ILevelWrapper levelWrapper)
	{
		super(column, levelWrapper);
		this.levelWrapper = levelWrapper;
		this.cubicWorld = (ICubicWorld) column.getWorld();
		this.cubeProvider = this.cubicWorld.getCubeCache();
		this.heightRange = CcHeightRange.get(column.getWorld());
		
		boolean usable = false;
		if (!column.getClass().getName().contains("EmptyColumn"))
		{
			try
			{
				for (ICube cube : ((IColumn) column).getLoadedCubes())
				{
					if (cube != null && !cube.isEmpty()
						&& cube.getCoords().getMaxBlockY() >= this.heightRange[0]
						&& cube.getCoords().getMinBlockY() < this.heightRange[1])
					{
						usable = true;
						break;
					}
				}
			}
			catch (Throwable ignored) { }
		}
		this.dataUsable = usable;
	}
	
	
	//=========//
	// helpers //
	//=========//
	//region
	
	private ICube getLoadedCube(int relX, int relY, int relZ)
	{
		int worldX = this.getChunkPos().getMinBlockX() + relX;
		int worldZ = this.getChunkPos().getMinBlockZ() + relZ;
		
		// ">> 4" is a floor division, so negative Y values work too
		return this.cubeProvider.getLoadedCube(new CubePos(worldX >> 4, relY >> 4, worldZ >> 4));
	}
	
	private ExtendedBlockStorage getStorage(ICube cube)
	{
		return (cube == null) ? null : cube.getStorage();
	}
	
	//endregion
	
	
	
	//===========//
	// overrides //
	//===========//
	//region
	
	@Override
	public int getInclusiveMinBuildHeight() { return this.heightRange[0]; }
	
	@Override
	public int getExclusiveMaxBuildHeight() { return this.heightRange[1]; }
	
	@Override
	public int getHeight() { return this.getMaxNonEmptyHeight(); }
	
	
	@Override
	public int getMinNonEmptyHeight()
	{
		if (this.minNonEmptyHeight != Integer.MIN_VALUE)
		{
			return this.minNonEmptyHeight;
		}
		
		int lowest = Integer.MAX_VALUE;
		IColumn column = (IColumn) this.getChunk();
		for (ICube cube : column.getLoadedCubes())
		{
			if (cube == null || cube.isEmpty())
			{
				continue;
			}
			int cubeMinY = cube.getCoords().getMinBlockY();
			int cubeMaxY = cube.getCoords().getMaxBlockY();
			// cubes outside the DH height window (e.g. CC's low vanilla shell)
			// must not drag the bottom of the LOD column down to the window floor
			if (cubeMaxY <= VANILLA_SHELL_TOP || cubeMaxY < this.heightRange[0]
					|| cubeMinY >= this.heightRange[1])
			{
				continue;
			}
			lowest = Math.min(lowest, cubeMinY);
		}
		
		this.minNonEmptyHeight = (lowest == Integer.MAX_VALUE)
				? this.heightRange[0]
				: Math.max(this.heightRange[0], lowest);
		if (this.minNonEmptyHeight >= this.heightRange[1])
		{
			this.minNonEmptyHeight = this.heightRange[1] - 1;
		}
		return this.minNonEmptyHeight;
	}
	
	@Override
	public int getMaxNonEmptyHeight()
	{
		if (this.maxNonEmptyHeight != Integer.MIN_VALUE)
		{
			return this.maxNonEmptyHeight;
		}
		
		int highest = Integer.MIN_VALUE;
		IColumn column = (IColumn) this.getChunk();
		for (ICube cube : column.getLoadedCubes())
		{
			if (cube == null || cube.isEmpty())
			{
				continue;
			}
			int cubeMinY = cube.getCoords().getMinBlockY();
			int cubeMaxY = cube.getCoords().getMaxBlockY();
			if (cubeMaxY <= VANILLA_SHELL_TOP || cubeMaxY < this.heightRange[0]
					|| cubeMinY >= this.heightRange[1])
			{
				continue;
			}
			highest = Math.max(highest, cubeMaxY);
		}
		
		this.maxNonEmptyHeight = (highest == Integer.MIN_VALUE)
				? this.heightRange[0] + 1
				: Math.min(this.heightRange[1], highest);
		if (this.maxNonEmptyHeight <= this.heightRange[0])
		{
			this.maxNonEmptyHeight = this.heightRange[0] + 1;
		}
		return this.maxNonEmptyHeight;
	}
	
	
	@Override
	public void createDhHeightMaps()
	{
		super.createDhHeightMaps();
		if (diagHeightMapLogged < 4)
		{
			diagHeightMapLogged++;
			try
			{
				int nonAir = this.getNonAirHeightMapValue(8, 8);
				int solid = this.getSolidHeightMapValue(8, 8);
				LOGGER.info("[DH-CC] heightmap at " + this.getChunkPos()
						+ " min=" + this.getMinNonEmptyHeight()
						+ " max=" + this.getMaxNonEmptyHeight()
						+ " nonAir=" + nonAir + " solid=" + solid
						+ " block@nonAir=" + this.getBlockState(8, nonAir, 8)
						+ " block@min=" + this.getBlockState(8, this.getMinNonEmptyHeight(), 8));
			}
			catch (Throwable ignored) { }
		}
	}
	
	
	@Override
	public IBlockStateWrapper getBlockState(int relX, int relY, int relZ)
	{
		// no validation here: the column may not have every cube loaded and
		// getBlockState() is called in a very hot loop by the LOD builder
		ICube cube = this.getLoadedCube(relX, relY, relZ);
		if (cube == null)
		{
			return BlockStateWrapper.AIR;
		}
		
		IBlockState blockState = cube.getBlockState(relX & 15, relY & 15, relZ & 15);
		if (blockState == null)
		{
			return BlockStateWrapper.AIR;
		}
		return BlockStateWrapper.fromBlockState(blockState, this.levelWrapper);
	}
	
	@Override
	public IBlockStateWrapper getBlockState(int relX, int relY, int relZ, IMutableBlockPosWrapper mcBlockPos, IBlockStateWrapper guess)
	{
		return this.getBlockState(relX, relY, relZ);
	}
	
	
	@Override
	public int getDhSkyLight(int relX, int relY, int relZ)
	{
		ExtendedBlockStorage storage = this.getStorage(this.getLoadedCube(relX, relY, relZ));
		if (storage == null)
		{
			// missing cube: assume open sky so the LOD isn't rendered pitch black
			return 15;
		}
		return storage.getSkyLight(relX & 15, relY & 15, relZ & 15);
	}
	
	@Override
	public int getDhBlockLight(int relX, int relY, int relZ)
	{
		ExtendedBlockStorage storage = this.getStorage(this.getLoadedCube(relX, relY, relZ));
		if (storage == null)
		{
			return 0;
		}
		return storage.getBlockLight(relX & 15, relY & 15, relZ & 15);
	}
	
	//endregion
	
	
	@Override
	public String toString() { return "CcChunkWrapper" + this.getChunkPos(); }
	
}
