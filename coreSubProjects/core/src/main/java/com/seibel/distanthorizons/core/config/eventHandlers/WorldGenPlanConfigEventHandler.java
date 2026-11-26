package com.seibel.distanthorizons.core.config.eventHandlers;

import com.seibel.distanthorizons.api.enums.worldGeneration.EDhApiGeneratorPlan;
import com.seibel.distanthorizons.core.config.Config;
import com.seibel.distanthorizons.core.config.listeners.IConfigListener;
import com.seibel.distanthorizons.core.config.types.ConfigEntry;
import com.seibel.distanthorizons.core.dependencyInjection.SingletonInjector;
import com.seibel.distanthorizons.core.wrapperInterfaces.minecraft.IMinecraftSharedWrapper;

public class WorldGenPlanConfigEventHandler implements IConfigListener, ConfigEntry.IShowEnumOptionFunc<EDhApiGeneratorPlan>
{
	public static WorldGenPlanConfigEventHandler INSTANCE = new WorldGenPlanConfigEventHandler();
	/** resolved on demand; the wrapper isn't bound yet when this class is first loaded */
	public static IMinecraftSharedWrapper MC_SHARED = null;
	
	
	/** private since we only ever need one handler at a time */
	private WorldGenPlanConfigEventHandler() { }
	
	
	private static IMinecraftSharedWrapper getMcShared()
	{
		IMinecraftSharedWrapper wrapper = MC_SHARED;
		if (wrapper == null)
		{
			wrapper = SingletonInjector.INSTANCE.get(IMinecraftSharedWrapper.class);
			MC_SHARED = wrapper;
		}
		return wrapper;
	}
	
	
	@Override
	public void onConfigValueSet()
	{
		IMinecraftSharedWrapper mcShared = getMcShared();
		if (mcShared != null && mcShared.supportsSurfaceGeneration())
		{
			// all options are available, we don't need to do anything;
			return;
		}
		
		// before the wrapper exists we can't tell whether surface generation is
		// supported, so leave the configured value alone instead of forcing
		// CHUNKS_ONLY (the initializer rewrites it anyway on 1.12.2)
		if (mcShared == null)
		{
			return;
		}
		
		EDhApiGeneratorPlan genPlan = Config.Common.WorldGenerator.generatorPlan.get();
		if (genPlan.surfaceGenEnabled)
		{
			// this generator isn't supported on this MC version,
			Config.Common.WorldGenerator.generatorPlan.set(EDhApiGeneratorPlan.CHUNKS_ONLY);
		}
	}
	
	@Override
	public void onUiModify() { /* do nothing, we only care about modified config values */ }
	
	@Override 
	public boolean shouldShowEnum(EDhApiGeneratorPlan genPlan)
	{
		IMinecraftSharedWrapper mcShared = getMcShared();
		if (mcShared != null && mcShared.supportsSurfaceGeneration())
		{
			// all options are available, we don't need to check anything;
			return true;
		}
		
		return !genPlan.surfaceGenEnabled;
	}
	
	
	
}
