package com.seibel.distanthorizons.forge112;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Minimal, reflection based Optifine access for the 1.12.2 build.
 * <p>
 * DH has no Iris/Optifine compat accessor on this MC version, but Optifine
 * shaders replace the framebuffer and shader program used while the world is
 * being rendered. Knowing about them lets DH avoid corrupting that state.
 * <p>
 * All methods are fail-safe: if Optifine isn't installed (or the internal
 * layout doesn't match) they return neutral values.
 */
public final class OptifineCompat
{
	private static boolean initialized = false;
	private static boolean optifinePresent = false;
	
	/** net.optifine.shaders.Shaders */
	private static Class<?> shadersClass;
	private static Method getShaderPackNameMethod;
	private static Method isShadowPassMethod;
	/** net.optifine.shaders.Shaders.dfb (int framebuffer id) */
	private static Field dfbField;
	/** net.optifine.shaders.Shaders.dfbDepthTextures (IntBuffer) */
	private static Field dfbDepthTexturesField;
	private static Field framebufferObjectField;
	
	
	private OptifineCompat() { }
	
	
	private static void init()
	{
		if (initialized)
		{
			return;
		}
		initialized = true;
		
		try
		{
			shadersClass = Class.forName("net.optifine.shaders.Shaders");
			optifinePresent = true;
		}
		catch (Throwable e)
		{
			optifinePresent = false;
			return;
		}
		
		try
		{
			getShaderPackNameMethod = shadersClass.getDeclaredMethod("getShaderPackName");
			getShaderPackNameMethod.setAccessible(true);
		}
		catch (Throwable ignored) { }
		
		try
		{
			isShadowPassMethod = shadersClass.getDeclaredMethod("isShadowPass");
			isShadowPassMethod.setAccessible(true);
		}
		catch (Throwable ignored) { }
		
		try
		{
			dfbField = shadersClass.getDeclaredField("dfb");
			dfbField.setAccessible(true);
		}
		catch (Throwable ignored) { }
		
		try
		{
			dfbDepthTexturesField = shadersClass.getDeclaredField("dfbDepthTextures");
			dfbDepthTexturesField.setAccessible(true);
		}
		catch (Throwable ignored) { }
		
		try
		{
			framebufferObjectField = Class.forName("net.minecraft.client.shader.Framebuffer")
					.getDeclaredField("framebufferObject");
			framebufferObjectField.setAccessible(true);
		}
		catch (Throwable ignored) { }
	}
	
	
	public static boolean isOptifinePresent()
	{
		init();
		return optifinePresent;
	}
	
	/** true when a shader pack is currently loaded */
	public static boolean areShadersActive()
	{
		init();
		if (!optifinePresent || getShaderPackNameMethod == null)
		{
			return false;
		}
		
		try
		{
			Object name = getShaderPackNameMethod.invoke(null);
			return name != null;
		}
		catch (Throwable e)
		{
			return false;
		}
	}
	
	public static boolean isShadowPass()
	{
		init();
		if (!optifinePresent || isShadowPassMethod == null)
		{
			return false;
		}
		
		try
		{
			Object value = isShadowPassMethod.invoke(null);
			return value instanceof Boolean && (Boolean) value;
		}
		catch (Throwable e)
		{
			return false;
		}
	}
	
	/** Optifine's deferred/gbuffer framebuffer ID, or -1 when unavailable. */
	public static int getDeferredFramebufferId()
	{
		init();
		if (!optifinePresent || dfbField == null)
		{
			return -1;
		}
		
		try
		{
			return dfbField.getInt(null);
		}
		catch (Throwable e)
		{
			return -1;
		}
	}
	
	/** Depth texture of Optifine's gbuffer (needed by DH's vanilla-distance fade). */
	public static int getGbufferDepthTextureId()
	{
		init();
		if (!optifinePresent || dfbDepthTexturesField == null)
		{
			return -1;
		}
		
		try
		{
			java.nio.IntBuffer textures = (java.nio.IntBuffer) dfbDepthTexturesField.get(null);
			return (textures == null || textures.capacity() == 0) ? -1 : textures.get(0);
		}
		catch (Throwable e)
		{
			return -1;
		}
	}
	
}
