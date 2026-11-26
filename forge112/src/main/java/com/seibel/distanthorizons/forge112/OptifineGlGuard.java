package com.seibel.distanthorizons.forge112;

import net.minecraft.client.renderer.OpenGlHelper;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

import static com.seibel.distanthorizons.lwjgl.LWJGLServiceProvider.LWJGL;

/**
 * Saves and restores the GL state that Optifine's shader pipeline expects to be
 * left untouched while it renders the world.
 * <p>
 * DH renders inside {@code RenderGlobal.renderBlockLayer}, i.e. in the middle of
 * Optifine's shader passes. Binding its own framebuffer/program and leaving them
 * bound makes the following passes sample or draw into the wrong targets, which
 * shows up as corrupted terrain and invisible GUI.
 * <p>
 * When no shader pack is in use this is a cheap no-op, so vanilla rendering is
 * unaffected.
 */
public final class OptifineGlGuard implements AutoCloseable
{
	private static int maxTextureUnits = -1;
	
	private final boolean active;
	
	// framebuffer / program
	private int framebufferId;
	private int programId;
	private int vertexArrayId;
	private int arrayBufferId;
	private int elementArrayBufferId;
	
	// textures
	private int activeTextureUnit;
	private int[] texture2dBindings;
	
	// fixed function state
	private int[] viewport = new int[4];
	private int[] colorMask = new int[4];
	private boolean depthTest;
	private boolean depthMask;
	private int depthFunc;
	private boolean blend;
	private int blendSrcRgb;
	private int blendDstRgb;
	private int blendSrcAlpha;
	private int blendDstAlpha;
	private int blendEquationRgb;
	private int blendEquationAlpha;
	private boolean cullFace;
	private int cullMode;
	private boolean alphaTest;
	private int alphaFunc;
	private float alphaRef;
	private boolean scissorTest;
	private int[] scissorBox = new int[4];
	
	
	private OptifineGlGuard(boolean active) { this.active = active; }
	
	
	/** Returns a no-op guard unless Optifine shaders are currently active. */
	public static OptifineGlGuard create()
	{
		boolean active;
		try
		{
			active = OptifineCompat.areShadersActive();
		}
		catch (Throwable e)
		{
			active = false;
		}
		
		OptifineGlGuard guard = new OptifineGlGuard(active);
		if (active)
		{
			guard.capture();
		}
		return guard;
	}
	
	
	private void capture()
	{
		this.framebufferId = LWJGL.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING);
		this.programId = LWJGL.glGetInteger(GL20.GL_CURRENT_PROGRAM);
		this.vertexArrayId = LWJGL.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
		this.arrayBufferId = LWJGL.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
		this.elementArrayBufferId = LWJGL.glGetInteger(GL15.GL_ELEMENT_ARRAY_BUFFER_BINDING);
		
		if (maxTextureUnits < 0)
		{
			maxTextureUnits = Math.min(16, LWJGL.glGetInteger(GL20.GL_MAX_TEXTURE_IMAGE_UNITS));
		}
		this.activeTextureUnit = LWJGL.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
		this.texture2dBindings = new int[maxTextureUnits];
		for (int i = 0; i < maxTextureUnits; i++)
		{
			LWJGL.glActiveTexture(GL13.GL_TEXTURE0 + i);
			this.texture2dBindings[i] = LWJGL.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
		}
		LWJGL.glActiveTexture(this.activeTextureUnit);
		
		LWJGL.glGetIntegerv(GL11.GL_VIEWPORT, this.viewport);
		LWJGL.glGetIntegerv(GL11.GL_COLOR_WRITEMASK, this.colorMask);
		
		this.depthTest = LWJGL.glIsEnabled(GL11.GL_DEPTH_TEST);
		this.depthMask = LWJGL.glGetInteger(GL11.GL_DEPTH_WRITEMASK) == GL11.GL_TRUE;
		this.depthFunc = LWJGL.glGetInteger(GL11.GL_DEPTH_FUNC);
		
		this.blend = LWJGL.glIsEnabled(GL11.GL_BLEND);
		this.blendSrcRgb = LWJGL.glGetInteger(GL14.GL_BLEND_SRC_RGB);
		this.blendDstRgb = LWJGL.glGetInteger(GL14.GL_BLEND_DST_RGB);
		this.blendSrcAlpha = LWJGL.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
		this.blendDstAlpha = LWJGL.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
		this.blendEquationRgb = LWJGL.glGetInteger(GL20.GL_BLEND_EQUATION_RGB);
		this.blendEquationAlpha = LWJGL.glGetInteger(GL20.GL_BLEND_EQUATION_ALPHA);
		
		this.cullFace = LWJGL.glIsEnabled(GL11.GL_CULL_FACE);
		this.cullMode = LWJGL.glGetInteger(GL11.GL_CULL_FACE_MODE);
		
		this.alphaTest = LWJGL.glIsEnabled(GL11.GL_ALPHA_TEST);
		this.alphaFunc = LWJGL.glGetInteger(GL11.GL_ALPHA_TEST_FUNC);
		float[] alphaRef = new float[1];
		LWJGL.glGetFloatv(GL11.GL_ALPHA_TEST_REF, alphaRef);
		this.alphaRef = alphaRef[0];
		
		this.scissorTest = LWJGL.glIsEnabled(GL11.GL_SCISSOR_TEST);
		LWJGL.glGetIntegerv(GL11.GL_SCISSOR_BOX, this.scissorBox);
	}
	
	
	@Override
	public void close()
	{
		if (!this.active)
		{
			return;
		}
		
		LWJGL.glBindFramebuffer(GL30.GL_FRAMEBUFFER, this.framebufferId);
		LWJGL.glBindVertexArray(this.vertexArrayId);
		LWJGL.glBindBuffer(GL15.GL_ARRAY_BUFFER, this.arrayBufferId);
		LWJGL.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, this.elementArrayBufferId);
		
		for (int i = 0; i < this.texture2dBindings.length; i++)
		{
			LWJGL.glActiveTexture(GL13.GL_TEXTURE0 + i);
			LWJGL.glBindTexture(GL11.GL_TEXTURE_2D, this.texture2dBindings[i]);
		}
		LWJGL.glActiveTexture(this.activeTextureUnit);
		
		LWJGL.glViewport(this.viewport[0], this.viewport[1], this.viewport[2], this.viewport[3]);
		LWJGL.glColorMask(this.colorMask[0] != 0, this.colorMask[1] != 0, this.colorMask[2] != 0, this.colorMask[3] != 0);
		
		if (this.depthTest)
		{
			LWJGL.glEnable(GL11.GL_DEPTH_TEST);
		}
		else
		{
			LWJGL.glDisable(GL11.GL_DEPTH_TEST);
		}
		LWJGL.glDepthMask(this.depthMask);
		LWJGL.glDepthFunc(this.depthFunc);
		
		LWJGL.glBlendEquationSeparate(this.blendEquationRgb, this.blendEquationAlpha);
		LWJGL.glBlendFuncSeparate(this.blendSrcRgb, this.blendDstRgb, this.blendSrcAlpha, this.blendDstAlpha);
		if (this.blend)
		{
			LWJGL.glEnable(GL11.GL_BLEND);
		}
		else
		{
			LWJGL.glDisable(GL11.GL_BLEND);
		}
		
		if (this.cullFace)
		{
			LWJGL.glEnable(GL11.GL_CULL_FACE);
		}
		else
		{
			LWJGL.glDisable(GL11.GL_CULL_FACE);
		}
		LWJGL.glCullFace(this.cullMode);
		
		GL11.glAlphaFunc(this.alphaFunc, this.alphaRef);
		if (this.alphaTest)
		{
			GL11.glEnable(GL11.GL_ALPHA_TEST);
		}
		else
		{
			GL11.glDisable(GL11.GL_ALPHA_TEST);
		}
		
		GL11.glScissor(this.scissorBox[0], this.scissorBox[1], this.scissorBox[2], this.scissorBox[3]);
		if (this.scissorTest)
		{
			GL11.glEnable(GL11.GL_SCISSOR_TEST);
		}
		else
		{
			GL11.glDisable(GL11.GL_SCISSOR_TEST);
		}
		
		// program last, since the shader pipeline needs it for its next pass
		LWJGL.glUseProgram(this.programId);
	}
	
	
	/** true when a shader pack is active, in which case the saved state was restored */
	public boolean isActive() { return this.active; }
	
}
