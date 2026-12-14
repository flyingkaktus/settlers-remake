in vec3 vNorm, vWorld;
in vec2 vUv;
in float vLight;
uniform sampler2D uTex;
uniform int uUseTex, uAlphaTest, uUnlit, uUseTorso, uPass;
uniform vec3 uTorsoColor, uEye;
uniform float uVisibility, uShadow, uHaze;
uniform vec2 uBuildClip;
out vec4 oColor;

const vec3 horizon = vec3(0.84, 0.88, 0.82);
float randomValue(vec2 p) {
    vec3 k = fract(p.xyx * vec3(0.1031, 0.1030, 0.0973));
    k += dot(k, k.yzx + 33.33);
    return fract((k.x + k.y) * k.z);
}
float noise2(vec2 p) {
    vec2 i = floor(p), f = smoothstep(vec2(0), vec2(1), fract(p));
    return mix(mix(randomValue(i), randomValue(i + vec2(1,0)), f.x),
               mix(randomValue(i + vec2(0,1)), randomValue(i + 1.0), f.x), f.y);
}
vec3 sky(vec3 ray) {
    float altitude = max(0.0, ray.y);
    vec3 blue = mix(horizon, vec3(0.31, 0.63, 0.91), 1.0 - exp(-4.2 * altitude));
    vec2 p = ray.xz * 2.4 / (altitude + 0.08);
    float clouds = noise2(p) * 0.60 + noise2(p * 2.4) * 0.26 + noise2(p * 5.1) * 0.14;
    blue = mix(blue, vec3(1.0, 0.98, 0.91), smoothstep(0.52, 0.76, clouds) * smoothstep(0.01, 0.18, altitude) * 0.8);
    float sun = max(dot(ray, normalize(vec3(-0.65, 0.9, 0.45))), 0.0);
    return blue + vec3(1.0, 0.85, 0.53) * (0.25 * pow(sun, 14.0) + 0.85 * pow(sun, 800.0));
}
// Background.TEXTURE_POSITIONS places the grass/flattened border masks (172..175)
// in row 19. Preserve the painted edge, but continue both materials across the
// triangle boundaries with the same repeating world coordinates as Background.
vec3 groundColor(vec3 painted, vec2 cell) {
    vec2 grid = vec2(vWorld.x, vWorld.z / 0.8660254);
    bool isGrass = cell.x < 5.0 && cell.y < 5.0;
    bool isDirt = cell.x >= 25.0 && cell.x < 30.0 && cell.y >= 5.0 && cell.y < 10.0;
    bool isEdge = cell.y == 19.0 && cell.x >= 1.0 && cell.x <= 4.0;
    if (!isGrass && !isDirt && !isEdge) return painted;
    // The fifth atlas cell repeats the first, so samples at the wrap stay inside.
    vec2 local = (mod(grid * 16.0 + vec2(7.5, -0.5), 128.0) + 0.5) / 1024.0;
    vec3 grass = texture(uTex, local).rgb;
    vec3 dirt = texture(uTex, local + vec2(25.0, 5.0) / 32.0).rgb;
    if (isGrass) return grass;
    if (isDirt) return dirt;
    float edge = smoothstep(0.0, 0.10, painted.r - painted.g);
    vec3 material = mix(grass, dirt, edge);
    return material * mix(0.65, 1.0, smoothstep(0.12, 0.40, max(painted.r, painted.g)));
}

void main() {
    if (uBuildClip.x > 0.0 && vWorld.y > uBuildClip.y) discard;
    if (uPass == 4) {
        oColor = texture(uTex, vUv);
        if (oColor.a < 0.05) discard;
        oColor.a *= uVisibility;
        if (oColor.a <= 0.002) discard;
        return;
    }
    if (uPass == 5) {
        float r = length(vUv - 0.5);
        if (r < 0.34 || r > 0.49) discard;
        oColor = r < 0.37 || r > 0.46 ? vec4(0.18, 0.10, 0.03, 1) : vec4(1, 0.85, 0.34, 1);
        return;
    }
    if (uPass == 2) {
        oColor = vec4(sky(normalize(vWorld)), 1.0);
        return;
    }
    float distanceToEye = length(vWorld - uEye);
    float haze = smoothstep(5.0, 40.0, distanceToEye);
    haze = mix(haze * 0.38 * uHaze, smoothstep(0.0, 0.35, uHaze), smoothstep(27.0, 40.0, distanceToEye));
    if (uPass == 3) {
        float shadow = 1.0 - smoothstep(0.05, 1.0, length(vUv * 2.0 - 1.0));
        oColor = vec4(0.12, 0.075, 0.035, shadow * uShadow * (1.0 - haze));
        return;
    }
    vec2 uv = vUv;
    if (uPass == 1) {
        // The landscape atlas packs transition tiles without a gutter. Keep the
        // linear filter inside the current 32-pixel cell along shared edges.
        vec2 cell = uv * 32.0;
        vec2 inset = 16.0 / vec2(textureSize(uTex, 0));
        uv = (floor(cell) + clamp(fract(cell), inset, 1.0 - inset)) / 32.0;
    }
    vec4 t = uUseTex == 1 ? texture(uTex, uv) : vec4(1);
    vec3 base = t.rgb;
    if (uPass == 1) {
        vec2 cell = floor(uv * 32.0);
        base = pixelWater(groundColor(base, cell), uv, vWorld.xz) * vLight;
    } else {
        if (uUseTorso == 1 && t.a < 0.1 && t.r > 0.5) base = uTorsoColor * t.b;
        else if (uAlphaTest == 1 && t.a < 0.5) discard;
        if (uUnlit == 0) base = daylight(base, vNorm);
        base *= uVisibility;
    }
    oColor = vec4(mix(base, horizon, haze), 1.0);
}
