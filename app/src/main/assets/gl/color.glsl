// Mot luot ve gom chinh mau tay va bo loc mau.
uniform float uExp, uCon, uHi, uSh, uSat, uVib, uTemp, uTint, uHue, uFade, uSharp, uClar, uVig, uGrain;
uniform float uLook;        // do dam cua bo loc mau
uniform vec4 uL1;           // sang, tuong phan, bao hoa, phai
uniform vec3 uLs, uLh;      // mau am vao vung toi / vung sang (0 = giu nguyen)
uniform vec3 uLg;           // gamma tung kenh
vec3 contrast(vec3 c, float k) { return (c - 0.5) * k + 0.5; }
vec3 local(vec2 uv, vec3 c) {
  if (uSharp > 0.0) { vec2 e = max(1.0, min(uRes.x, uRes.y) / 1100.0) / uRes; vec3 b = T(uv + vec2(e.x, 0.0)).rgb + T(uv - vec2(e.x, 0.0)).rgb + T(uv + vec2(0.0, e.y)).rgb + T(uv - vec2(0.0, e.y)).rgb; c += (c - b * 0.25) * uSharp * 2.2; }
  if (uClar != 0.0) { vec2 px = 0.03 * min(uRes.x, uRes.y) / uRes; float s = 0.0; for (int i = 1; i <= 16; i++) { float f = float(i), t = f * 2.39996; s += lum(T(uv + px * sqrt(f / 16.0) * vec2(cos(t), sin(t))).rgb); } float l = lum(c); c += (l - s / 16.0) * uClar * 0.8 * (1.0 - abs(l * 2.0 - 1.0) * 0.6); }
  return c;
}
void main() {
  vec4 t = T(vUv); float a = max(t.a, 1e-4); vec3 c = clamp(local(vUv, t.rgb) / a, 0.0, 1.0);
  c *= pow(2.0, uExp * 1.5);
  c *= vec3(1.0 + uTemp * 0.22, 1.0 - uTint * 0.14, 1.0 - uTemp * 0.24) * vec3(1.0 + uTint * 0.07, 1.0, 1.0 + uTint * 0.07);
  float l = lum(c);
  c += c * uSh * 1.1 * (1.0 - smoothstep(0.0, 0.55, l)); c += uHi * 0.38 * smoothstep(0.45, 1.0, l) * (uHi > 0.0 ? 1.0 - 0.5 * l : l);
  c = contrast(c, 1.0 + uCon * (uCon > 0.0 ? 0.9 : 0.6));
  if (uHue != 0.0) { vec3 h = rgb2hsv(clamp(c, 0.0, 1.0)); h.x = fract(h.x + uHue * 0.5); c = hsv2rgb(h); }
  l = lum(c); float mx = max(c.r, max(c.g, c.b)), mn = min(c.r, min(c.g, c.b)); float s = mx - mn;
  c = mix(vec3(l), c, max(0.0, 1.0 + uSat + uVib * (1.0 - clamp(s, 0.0, 1.0)) * 0.9));
  c = mix(c, c * 0.8 + 0.14, uFade);
  c = clamp(c, 0.0, 1.0);
  if (uLook > 0.0) {
    vec3 k = pow(c, uLg) * (1.0 + uL1.x); k = contrast(k, 1.0 + uL1.y); float m = lum(k); k = mix(vec3(m), k, 1.0 + uL1.z); m = clamp(m, 0.0, 1.0);
    k += uLs * (1.0 - m) * (1.0 - m) + uLh * m * m; k = mix(k, k * 0.82 + 0.13, uL1.w); c = mix(c, clamp(k, 0.0, 1.0), uLook);
  }
  vec2 q = vUv - 0.5; c *= 1.0 - uVig * smoothstep(0.12, 0.62, dot(q, q) * 1.35);
  c += (hash(vUv * uRes + fract(uTime) * 61.0) - 0.5) * 0.28 * uGrain;
  gl_FragColor = vec4(clamp(c, 0.0, 1.0) * t.a, t.a);
}
