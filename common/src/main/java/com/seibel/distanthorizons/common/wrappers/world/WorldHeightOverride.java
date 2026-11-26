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

package com.seibel.distanthorizons.common.wrappers.world;

/**
 * Allows loader specific code to change the height range DH uses for a level.
 *
 * CubicChunks reports a "infinite" range (e.g. -1073741824 .. 1073741824),
 * but DH's data format can only store 6095 blocks of height. The CubicChunks
 * bridge therefore clamps the range to a window the format supports.
 *
 * When no resolver is registered the vanilla values are returned unchanged.
 */
public final class WorldHeightOverride
{
	/** @return the height to use, or {@code fallback} if this level can't be handled */
	public interface Resolver
	{
		int resolve(Object level, int fallback);
	}
	
	public static volatile Resolver MIN_HEIGHT = null;
	public static volatile Resolver MAX_HEIGHT = null;
	
	
	private WorldHeightOverride() { }
	
	
	public static int minHeight(Object level, int fallback)
	{
		Resolver resolver = MIN_HEIGHT;
		return (resolver == null) ? fallback : resolver.resolve(level, fallback);
	}
	
	public static int maxHeight(Object level, int fallback)
	{
		Resolver resolver = MAX_HEIGHT;
		return (resolver == null) ? fallback : resolver.resolve(level, fallback);
	}
	
}
