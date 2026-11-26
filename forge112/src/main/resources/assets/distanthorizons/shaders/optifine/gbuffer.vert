#version 330 core

// DH compressed vertex format (same attribute order as DH's terrain shader)
layout(location = 0) in uvec4 vPosition;
layout(location = 1) in vec4 color;
layout(location = 2) in uvec4 irisData;
layout(location = 3) in uvec4 offsetData;
layout(location = 4) in uvec4 uvNormal;

uniform mat4 uCombinedMatrix;
uniform vec3 uModelOffset;
uniform bool uHasOffsetData;

out vec4 vColor;
out vec3 vWorldPos;

void main()
{
    vec3 position = vec3(vPosition.xyz);
    if (uHasOffsetData)
    {
        position += vec3(offsetData.xyz) / 256.0;
        if ((offsetData.w & 1u) != 0u)
        {
            position -= vec3(greaterThan(vPosition.xyz, uvec3(32767u))) * 65536.0;
        }
    }
    
    vec3 world = position + uModelOffset;
    vWorldPos = world;
    vColor = color;
    
    gl_Position = uCombinedMatrix * vec4(world, 1.0);
}
