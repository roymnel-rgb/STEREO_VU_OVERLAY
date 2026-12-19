// Post passes for the Ultra tier.
//   POST_BLUR : separable 9-tap gaussian
//   POST_COMP : supersample-resolve + bloom + tonemap into the final target

in vec2 v_uv;
layout(location = 0) out vec4 o0;

#ifdef POST_BLUR
uniform sampler2D u_src;
uniform vec2 u_texel;  // direction * (1 / dst size)
void main() {
    const float w[5] = float[5](0.227027, 0.1945946, 0.1216216, 0.054054, 0.016216);
    vec3 c = texture(u_src, v_uv).rgb * w[0];
    for (int i = 1; i < 5; i++) {
        vec2 o = u_texel * float(i) * 1.35;
        c += texture(u_src, v_uv + o).rgb * w[i];
        c += texture(u_src, v_uv - o).rgb * w[i];
    }
    o0 = vec4(c, 1.0);
}
#endif

#ifdef POST_COMP
uniform sampler2D u_scene;
uniform sampler2D u_bloom1;
uniform sampler2D u_bloom2;
uniform vec2 u_dst;  // output size in pixels
uniform float u_bloom;
void main() {
    vec2 px = 0.25 / u_dst;
    vec4 c = texture(u_scene, v_uv + vec2(-px.x, -px.y)) + texture(u_scene, v_uv + vec2(px.x, -px.y))
           + texture(u_scene, v_uv + vec2(-px.x, px.y)) + texture(u_scene, v_uv + vec2(px.x, px.y));
    c *= 0.25;
    vec3 b = texture(u_bloom1, v_uv).rgb * 0.55 + texture(u_bloom2, v_uv).rgb * 0.75;
    c.rgb += b * u_bloom;
    c.a = max(c.a, clamp(dot(b, vec3(0.33)) * u_bloom * 2.0, 0.0, 1.0));
    o0 = finishColor(c, gl_FragCoord.xy);
}
#endif
