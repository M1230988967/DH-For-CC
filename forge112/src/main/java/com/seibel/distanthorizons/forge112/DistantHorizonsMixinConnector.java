package com.seibel.distanthorizons.forge112;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.spongepowered.asm.mixin.Mixins;
import org.spongepowered.asm.mixin.connect.IMixinConnector;
import zone.rong.mixinbooter.service.ModDiscoverer;

public class DistantHorizonsMixinConnector implements IMixinConnector
{
	private static final Logger LOGGER = LogManager.getLogger();
	
	@Override
	public void connect()
	{
		Mixins.addConfiguration("DistantHorizons.default.mixins.json");
		// gregtech / lumenized compat mixins were removed from this build.
		if (!isIrisLoaded())
		{
			Mixins.addConfiguration("DistantHorizons.iris.mixins.json");
		}
	}
	
	private boolean isIrisLoaded()
	{
		try
		{
			Class.forName("net.irisshaders.iris.api.v0.IrisApi", false, DistantHorizonsMixinConnector.class.getClassLoader());
			LOGGER.info("DistantHorizonsMixins: Iris is detected.");
			return true;
		}
		catch (ClassNotFoundException e)
		{
			LOGGER.info("DistantHorizonsMixins: Iris is not detected.");
			return false;
		}
	}
	
}
