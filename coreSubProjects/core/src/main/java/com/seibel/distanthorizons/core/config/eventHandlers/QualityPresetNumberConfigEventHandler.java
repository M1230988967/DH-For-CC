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

import com.seibel.distanthorizons.api.enums.config.quickOptions.EDhApiQualityPreset;
import com.seibel.distanthorizons.core.config.Config;
import com.seibel.distanthorizons.core.config.listeners.IConfigListener;

/**
 * Maps the numeric quality-preset field shown next to the quality preset button
 * onto the actual preset enum. 1 = CUSTOM, 2 = MINIMUM, 3 = LOW, 4 = MEDIUM,
 * 5 = HIGH, 6 = EXTREME.
 */
public class QualityPresetNumberConfigEventHandler implements IConfigListener
{
	public static final QualityPresetNumberConfigEventHandler INSTANCE = new QualityPresetNumberConfigEventHandler();
	
	private static boolean syncing = false;
	
	private QualityPresetNumberConfigEventHandler() { }
	
	@Override
	public void onConfigValueSet() { sync(); }
	
	@Override
	public void onUiModify() { sync(); }
	
	private static void sync()
	{
		if (syncing) return;
		syncing = true;
		try
		{
			int number = Config.Client.qualityPresetNumber.get();
			EDhApiQualityPreset[] presets = EDhApiQualityPreset.values();
			if (number >= 1 && number <= presets.length)
			{
				Config.Client.qualityPresetSetting.set(presets[number - 1]);
			}
			// keep the field showing the actual preset when it goes out of range
			else
			{
				Config.Client.qualityPresetNumber.set(
					Config.Client.qualityPresetSetting.get().ordinal() + 1);
			}
		}
		catch (Throwable ignored) { }
		finally
		{
			syncing = false;
		}
	}
}
