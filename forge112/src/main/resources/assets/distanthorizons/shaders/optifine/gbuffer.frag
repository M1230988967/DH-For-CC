#version 330 core

in vec4 vColor;
in vec3 vWorldPos;

uniform mat4 uViewMatrix;

// Complementary 1.12.2 gbuffer: 0 = albedo, 4 = view normal, 6 = material data
layout(location = 0) out vec4 gAlbedo;
layout(location = 4) out vec4 gNormal;
layout(location = 6) out vec4 gMaterial;

void main()
{
    gAlbedo = vec4(vColor.rgb, 1.0);
    
    // face normal from screen-space derivatives of the world position,
    // transformed into view space for the shader pack's composite passes
    vec3 worldNormal = normalize(cross(dFdx(vWorldPos), dFdy(vWorldPos)));
    gNormal = vec4(mat3(uViewMatrix) * worldNormal, 1.0);
    
    // smoothness, material mask, sky light factor, unused
    gMaterial = vec4(0.0, 0.0, 1.0, 1.0);
}
