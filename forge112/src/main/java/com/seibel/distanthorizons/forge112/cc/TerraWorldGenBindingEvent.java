package com.seibel.distanthorizons.forge112.cc;

import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.methods.events.abstractEvents.DhApiLevelLoadEvent;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiEventParam;
import com.seibel.distanthorizons.common.wrappers.world.ServerLevelWrapper;
import io.github.opencubicchunks.cubicchunks.api.world.ICubicWorld;
import net.minecraft.world.World;

/**
 * Registers the CubicChunks-aware LOD generator. The generator reads Terra++
 * elevation data when that mod is installed and falls back to plain loaded
 * cubes otherwise. Vanilla (non-CC) dimensions keep DH's native generator.
 */
public class TerraWorldGenBindingEvent extends DhApiLevelLoadEvent
{
	private static final com.seibel.distanthorizons.core.logging.DhLogger LOGGER =
			new com.seibel.distanthorizons.core.logging.DhLoggerBuilder().build();
	
	@Override
	public void onLevelLoad(DhApiEventParam<EventParam> event)
	{
		// A CC world can contain non-CC dimensions (for example the Nether when
		// CC isn't active there). Those must not be hijacked by our override.
		try
		{
			Object wrapper = event.value.levelWrapper;
			World mcWorld = (wrapper instanceof ServerLevelWrapper)
					? ((ServerLevelWrapper) wrapper).getWrappedMcObject() : null;
			if (mcWorld != null && !(mcWorld instanceof ICubicWorld))
			{
				return;
			}
		}
		catch (Throwable ignored) { }
		
		// Re-assert the plan here: the 1.12.2 initializer forces CHUNKS_ONLY after
		// mod construction, which would prevent the override from being called.
		try
		{
			com.seibel.distanthorizons.common.wrappers.minecraft.AbstractMinecraftSharedWrapper.supportsSurfaceGeneration = true;
			com.seibel.distanthorizons.core.config.Config.Common.WorldGenerator.generatorPlan
					.set(com.seibel.distanthorizons.api.enums.worldGeneration.EDhApiGeneratorPlan.SURFACE_ONLY);
		}
		catch (Throwable ignored) { }
		
		com.seibel.distanthorizons.api.objects.DhApiResult<java.lang.Void> result =
				DhApi.worldGenOverrides.registerWorldGeneratorOverride(
						event.value.levelWrapper, new TerraLodGenerator(event.value.levelWrapper));
		LOGGER.info("[DH-CC] generator bound for " + event.value.levelWrapper.getDimensionType()
				+ " success=" + (result != null && result.success)
				+ " Terra++=" + net.minecraftforge.fml.common.Loader.isModLoaded("terraplusplus"));
	}
}
