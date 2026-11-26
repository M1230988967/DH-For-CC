package com.seibel.distanthorizons.common.render.openGl.postProcessing.apply;

import com.seibel.distanthorizons.common.render.openGl.GlDhMetaRenderer;
import com.seibel.distanthorizons.common.render.openGl.glObject.GLState;
import com.seibel.distanthorizons.common.render.openGl.glObject.shader.GlShaderProgram;
import com.seibel.distanthorizons.common.render.openGl.postProcessing.GlScreenQuad;
import com.seibel.distanthorizons.common.render.openGl.util.GlAbstractShaderRenderer;
import com.seibel.distanthorizons.common.wrappers.minecraft.MinecraftGLWrapper;
import com.seibel.distanthorizons.core.render.RenderParam;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

import static com.seibel.distanthorizons.lwjgl.LWJGLServiceProvider.LWJGL;

/** Copies DH's rendered LODs into Optifine's gbuffer so shaders light them. */
public final class OptifineGbufferApplyShader extends GlAbstractShaderRenderer
{
	public static final OptifineGbufferApplyShader INSTANCE = new OptifineGbufferApplyShader();
	private static final MinecraftGLWrapper GLMC = MinecraftGLWrapper.INSTANCE;
	
	private int uSourceColorTexture;
	private int uSourceDepthTexture;
	
	private OptifineGbufferApplyShader() { }
	
	@Override
	public void onInit()
	{
		this.shader = new GlShaderProgram(
			"assets/distanthorizons/shaders/shared/gl/quad_apply.vert",
			"assets/distanthorizons/shaders/optifine/gbuffer_apply.frag",
			"vPosition");
		this.uSourceColorTexture = this.shader.getUniformLocation("uSourceColorTexture");
		this.uSourceDepthTexture = this.shader.getUniformLocation("uSourceDepthTexture");
	}
	
	public void render(RenderParam renderParam)
	{
		int targetFbo = com.seibel.distanthorizons.common.wrappers.minecraft.MinecraftRenderWrapper.INSTANCE.getTargetFramebuffer();
		int colorTex = GlDhMetaRenderer.INSTANCE.getActiveColorTextureId();
		int depthTex = GlDhMetaRenderer.INSTANCE.getActiveDepthTextureId();
		if (targetFbo <= 0 || colorTex <= 0 || depthTex <= 0)
		{
			return;
		}
		
		try (GLState state = new GLState())
		{
			this.init();
			this.shader.bind();
			
			GLMC.enableDepthTest();
			GLMC.glDepthFunc(GL11.GL_LEQUAL);
			GLMC.enableDepthMask();
			GLMC.disableBlend();
			LWJGL.glColorMask(true, true, true, true);
			
			GLMC.glActiveTexture(GL13.GL_TEXTURE0);
			GLMC.glBindTexture(colorTex);
			LWJGL.glUniform1i(this.uSourceColorTexture, 0);
			
			GLMC.glActiveTexture(GL13.GL_TEXTURE1);
			GLMC.glBindTexture(depthTex);
			LWJGL.glUniform1i(this.uSourceDepthTexture, 1);
			
			GLMC.glBindFramebuffer(GL30.GL_FRAMEBUFFER, targetFbo);
			GlScreenQuad.INSTANCE.render();
		}
		finally
		{
			this.shader.unbind();
		}
	}
}
