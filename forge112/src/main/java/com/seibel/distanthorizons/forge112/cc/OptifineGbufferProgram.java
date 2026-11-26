package com.seibel.distanthorizons.forge112.cc;

import com.seibel.distanthorizons.api.enums.rendering.EDhApiTerrainVertexFormat;
import com.seibel.distanthorizons.api.interfaces.override.rendering.IDhApiShaderProgram;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiRenderParam;
import com.seibel.distanthorizons.api.objects.math.DhApiVec3f;
import com.seibel.distanthorizons.common.render.openGl.glObject.shader.GlShaderProgram;
import com.seibel.distanthorizons.forge112.OptifineCompat;
import com.seibel.distanthorizons.common.wrappers.minecraft.MinecraftRenderWrapper;
import com.seibel.distanthorizons.core.util.math.DhMat4f;
import com.seibel.distanthorizons.core.util.math.DhVec3f;
import static com.seibel.distanthorizons.lwjgl.LWJGLServiceProvider.LWJGL;

/**
 * Experimental: renders DH's LOD geometry straight into Optifine's gbuffer.
 * NOT registered or enabled in this build (see CubicChunksBridge); kept only
 * as a reference for future shader-pack work. Do not use as-is.
 */
public final class OptifineGbufferProgram extends GlShaderProgram implements IDhApiShaderProgram
{
	private static final DhVec3f MODEL_POS = new DhVec3f();
	private static final DhMat4f COMBINED = new DhMat4f();
	
	private boolean initialized = false;
	private int uCombinedMatrix;
	private int uModelOffset;
	private int uHasOffsetData;
	private int uViewMatrix;
	private boolean hasOffsetData = true;
	
	public OptifineGbufferProgram()
	{
		super(
			"assets/distanthorizons/shaders/optifine/gbuffer.vert",
			"assets/distanthorizons/shaders/optifine/gbuffer.frag",
			new String[] {"vPosition", "color", "irisData", "offsetData", "uvNormal"});
	}
	
	public void tryInit()
	{
		if (this.initialized)
		{
			return;
		}
		this.uCombinedMatrix = this.getUniformLocation("uCombinedMatrix");
		this.uModelOffset = this.getUniformLocation("uModelOffset");
		this.uHasOffsetData = this.getUniformLocation("uHasOffsetData");
		this.uViewMatrix = this.getUniformLocation("uViewMatrix");
		this.initialized = true;
	}
	
	@Override public boolean overrideThisFrame()
	{
		return MinecraftRenderWrapper.shaderPackInUse && OptifineCompat.getDeferredFramebufferId() != -1;
	}
	@Override public int getId() { return this.id; }
	@Override public void free() { LWJGL.glDeleteProgram(this.id); }
	@Override public void bind() { LWJGL.glUseProgram(this.id); }
	@Override public void unbind() { LWJGL.glUseProgram(0); }
	@Override public void bindVertexBuffer(int vbo) { /* DH's VAO handles this */ }
	
	@Override
	public void fillUniformData(DhApiRenderParam renderParameters)
	{
		this.tryInit();
		
		COMBINED.set(renderParameters.dhProjectionMatrix);
		COMBINED.multiply(renderParameters.dhModelViewMatrix);
		this.setUniform(this.uCombinedMatrix, COMBINED);
		this.setUniform(this.uViewMatrix, renderParameters.mcModelViewMatrix);
		this.hasOffsetData = renderParameters.renderDefinition.getTerrainVertexFormat()
			== EDhApiTerrainVertexFormat.POS_META_COLOR_MATERIAL_NORMAL_TEXTURE_OFFSET;
		this.setUniform(this.uHasOffsetData, this.hasOffsetData);
	}
	
	@Override
	public void setModelOffsetPos(DhApiVec3f modelOffsetPos)
	{
		MODEL_POS.set(modelOffsetPos.x, modelOffsetPos.y, modelOffsetPos.z);
		this.setUniform(this.uModelOffset, MODEL_POS);
	}
}
