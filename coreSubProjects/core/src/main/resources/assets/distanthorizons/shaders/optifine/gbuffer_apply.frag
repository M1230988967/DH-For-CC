#version 330 core

in vec2 texCoord;

uniform sampler2D uSourceColorTexture;
uniform sampler2D uSourceDepthTexture;

// Complementary 1.12.2 gbuffer attachments
layout(location = 0) out vec4 gAlbedo;
layout(location = 4) out vec4 gNormal;
layout(location = 6) out vec4 gMaterial;

void main()
{
    float dhDepth = texture(uSourceDepthTexture, texCoord).r;
    // nothing was rendered here, leave the shader's terrain/sky untouched
    if (dhDepth >= 0.9999)
    {
        discard;
    }
    
    gAlbedo = vec4(texture(uSourceColorTexture, texCoord).rgb, 1.0);
    // flat upward normal in view space; the pack's lighting/shadows still apply
    gNormal = vec4(0.0, 1.0, 0.0, 1.0);
    // smoothness, material mask, sky-light factor, unused
    gMaterial = vec4(0.0, 0.0, 1.0, 1.0);
    gl_FragDepth = dhDepth;
}
