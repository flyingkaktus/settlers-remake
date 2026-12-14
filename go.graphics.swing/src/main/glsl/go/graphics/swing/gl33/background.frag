#version 330

//include water.glsl
in vec2 waterPosition;
in float frag_color;
in vec2 frag_texcoord;

out vec4 fragColor;

uniform sampler2D texHandle;

void main() {
	fragColor = texture(texHandle, frag_texcoord);
	fragColor.rgb = pixelWater(fragColor.rgb, frag_texcoord, waterPosition) * frag_color;
}
