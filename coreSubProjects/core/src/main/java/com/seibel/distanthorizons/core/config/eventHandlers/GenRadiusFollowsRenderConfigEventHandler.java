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

package com.seibel.distanthorizons.core.config.eventHandlers;

import com.seibel.distanthorizons.core.config.Config;
import com.seibel.distanthorizons.core.config.listeners.IConfigListener;

/**
 * Keeps the server-side generation radii in sync with the client render radius.
 * Without this, raising the render distance above the generation distance makes
 * DH request data sources the server refuses to generate, which leaves holes in
 * the far LOD.
 */
public class GenRadiusFollowsRenderConfigEventHandler implements IConfigListener
{
	public static final GenRadiusFollowsRenderConfigEventHandler INSTANCE = new GenRadiusFollowsRenderConfigEventHandler();
	
	private static boolean syncing = false;
	
	private GenRadiusFollowsRenderConfigEventHandler() { }
	
	@Override
	public void onConfigValueSet()
	{
		sync();
	}
	
	@Override
	public void onUiModify()
	{
		sync();
	}
	
	private static void sync()
	{
		if (syncing) return;
		syncing = true;
		try
		{
			int renderRadius = Config.Client.Advanced.Graphics.Quality.lodChunkRenderDistanceRadius.get();
			// The server refuses requests beyond these values; they must be at
			// least as large as the render radius or far LOD data never arrives.
			Config.Server.maxGenerationRequestDistance.set(renderRadius);
			Config.Server.realTimeUpdateDistanceRadiusInChunks.set(renderRadius);
		}
		catch (Throwable ignored) { }
		finally
		{
			syncing = false;
		}
	}
}
