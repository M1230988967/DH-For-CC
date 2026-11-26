package com.seibel.distanthorizons.forge112;

/**
 * Simple flags class with no dependencies, safe to load from any thread
 * including the FML splash thread.
 */
public class MixinFlags 
{
	/** will be set to true if the mixin is applied */
    public static volatile boolean framebufferMixinEnabled = false;
	
	/** true when CubicChunks is installed and the CC bridge has been set up */
	public static volatile boolean cubicChunksLoaded = false;
	
	/** guards against registering the CC bridge twice */
	public static volatile boolean cubicChunksBridgeEnabled = false;
}
