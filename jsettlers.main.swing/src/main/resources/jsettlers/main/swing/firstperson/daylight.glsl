vec3 daylight(vec3 base, vec3 normal) {
    vec3 n = length(normal) > 0.001 ? normalize(normal) : vec3(0, 1, 0);
    float sun = max(dot(n, normalize(vec3(-0.65, 0.9, 0.45))), 0.0);
    // The projected artwork already contains shadows and warm roof highlights.
    vec3 ambient = mix(vec3(0.69, 0.64, 0.60), vec3(0.91, 0.93, 0.96), n.y * 0.5 + 0.5);
    return base * (ambient + vec3(0.24, 0.22, 0.18) * sun);
}
