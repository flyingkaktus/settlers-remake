#version 330 core
layout(location=0) in vec3 aPos;
layout(location=1) in vec3 aNorm;
layout(location=2) in vec2 aUv;
uniform mat4 uModel, uMvp;
uniform int uPass;
out vec3 vNorm, vWorld;
out vec2 vUv;
out float vLight;

void main() {
    vWorld = (uModel * vec4(aPos, 1)).xyz;
    gl_Position = uMvp * vec4(aPos, 1);
    // BackgroundDrawHandle stores (grid.xyz, uv.xy, brightness) in attributes 0..2.
    vUv = uPass == 1 ? aNorm.xy : aUv;
    vLight = uPass == 1 ? aUv.x : 1.0;
    vNorm = vec3(0, 1, 0);
    if (uPass == 0) vNorm = transpose(inverse(mat3(uModel))) * aNorm;
    if (uPass == 2) {
        gl_Position = vec4(aUv * 2.0 - 1.0, 1.0, 1.0);
        vWorld = (uMvp * gl_Position).xyz;
    }
}
