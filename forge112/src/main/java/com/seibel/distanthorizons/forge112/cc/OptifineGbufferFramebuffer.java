package com.seibel.distanthorizons.forge112.cc;

import com.seibel.distanthorizons.api.interfaces.override.rendering.IDhApiFramebuffer;
import com.seibel.distanthorizons.forge112.OptifineCompat;
import com.seibel.distanthorizons.common.wrappers.minecraft.MinecraftRenderWrapper;
import org.lwjgl.opengl.GL30;

/**
 * Experimental: renders DH directly into Optifine's gbuffer. NOT registered or
 * enabled in this build (see CubicChunksBridge); kept only as a reference for
 * future shader-pack work. Do not use as-is.
 */
public final class OptifineGbufferFramebuffer implements IDhApiFramebuffer
{
	@Override public boolean overrideThisFrame()
	{
		return MinecraftRenderWrapper.shaderPackInUse && OptifineCompat.getDeferredFramebufferId() != -1;
	}
	@Override public void bind() { GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, getId()); }
	@Override public int getId()
	{
		int dfb = OptifineCompat.getDeferredFramebufferId();
		return dfb > 0 ? dfb : MinecraftRenderWrapper.getTargetFramebufferStatic();
	}
	@Override public int getStatus() { return GL30.GL_FRAMEBUFFER_COMPLETE; }
	@Override public void addDepthAttachment(int textureId, boolean isCombinedStencil) { /* owned by Optifine */ }
	@Override public void addColorAttachment(int textureIndex, int textureId) { /* owned by Optifine */ }
	@Override public void destroy() { }
}
