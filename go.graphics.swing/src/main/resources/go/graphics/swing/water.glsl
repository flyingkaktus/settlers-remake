// Both cameras sample the same 16-pixel world grid at eight frames per game second.
uniform float uWaterFrame;

float rippleSeed(vec2 cell) {
    vec3 p = fract(cell.xyx * vec3(0.1031, 0.1030, 0.0973));
    p += dot(p, p.yzx + 33.33);
    return fract((p.x + p.y) * p.z);
}

// Short, stepped crests grow and recede at different phases in each patch.
float crest(vec2 pixel, float frame) {
    vec2 patchSize = vec2(28, 12);
    pixel.x += floor(pixel.y / patchSize.y) * 11.0;
    vec2 id = floor(pixel / patchSize);
    float seed = rippleSeed(id);
    float t = fract(frame / 32.0 + seed);
    float size = floor(9.0 * (1.0 - abs(2.0 * t - 1.0)));
    vec2 d = mod(pixel, patchSize) - vec2(10.0 + floor(seed * 8.0), 2.0 + floor(t * 7.0));
    d.y -= step(4.0, abs(d.x)) + step(7.0, abs(d.x));
    if (abs(d.x) >= size) return 0.0;
    if (d.y == 0.0) return size > 6.0 ? 1.0 : 0.53;
    return d.y == 1.0 ? -0.5 : 0.0;
}

vec3 pixelWater(vec3 painted, vec2 uv, vec2 world) {
    // Background.TEXTURE_POSITIONS: sea depths 10..17, shore 37..40,
    // river and depth transitions 52..111. Keep the land side of mixed tiles dry.
    vec2 c = floor(uv * 32.0);
    bool shore = c.x >= 30.0 && (c.y == 13.0 || c.y == 14.0);
    bool water = (c.y == 5.0 && c.x < 5.0) || ((c.y == 20.0 || c.y == 21.0) && c.x < 14.0)
        || (c.y == 15.0 && c.x >= 11.0) || c.y == 16.0 || (c.y == 17.0 && c.x < 5.0)
        || (c.y == 12.0 && (c.x == 25.0 || c.x == 31.0));
    if ((!water && !shore) || painted.b < max(painted.r, painted.g) + 0.055) return painted;
    vec2 p = floor(world * 16.0);
    float t = mod(uWaterFrame, 128.0);
    float wave = crest(p, t) + 0.55 * crest(floor(p * vec2(1.5, 1.0)) + vec2(41, 6), t * 0.75);
    float swell = sin(p.y * 0.38 - t * 0.19635 + sin(p.x * 0.15 + t * 0.098175));
    vec3 base = painted + vec3(0.008, 0.017, 0.020) * floor(swell * 1.8 + 0.5);
    // Follow the surf already painted into the sand transition, not the triangle outline.
    float wash = smoothstep(0.075, 0.32, painted.r);
    float foam = shore ? wash * (0.18 + 0.44 * step(0.15, swell)) : 0.0;
    return mix(base, vec3(0.82, 0.98, 1.0), clamp(foam + wave * 0.46, -0.12, 0.75));
}
