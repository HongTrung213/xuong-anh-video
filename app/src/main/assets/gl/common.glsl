precision highp float;
varying vec2 vUv;
uniform sampler2D uTex;   // khung hinh dau vao, alpha da nhan san, v = 1 la canh tren
uniform vec2 uRes;        // kich thuoc khung, pixel
uniform float uAmt;       // do manh 0..1
uniform float uTime;      // giay
const float PI = 3.14159265;
float lum(vec3 c) { return dot(c, vec3(0.299, 0.587, 0.114)); }
float hash(vec2 p) { p = fract(p * vec2(123.34, 456.21)); p += dot(p, p + 45.32); return fract(p.x * p.y); }
vec2 hash2(vec2 p) { float n = hash(p); return vec2(n, hash(p + n + 7.13)); }
float noise(vec2 p) {
  vec2 i = floor(p), f = fract(p); f = f * f * (3.0 - 2.0 * f);
  return mix(mix(hash(i), hash(i + vec2(1.0, 0.0)), f.x), mix(hash(i + vec2(0.0, 1.0)), hash(i + vec2(1.0, 1.0)), f.x), f.y);
}
float fbm(vec2 p) { float s = 0.0, a = 0.5; for (int i = 0; i < 5; i++) { s += a * noise(p); p = p * 2.03 + 17.1; a *= 0.5; } return s; }
vec3 hsv2rgb(vec3 c) { vec3 p = abs(fract(c.xxx + vec3(0.0, 2.0 / 3.0, 1.0 / 3.0)) * 6.0 - 3.0); return c.z * mix(vec3(1.0), clamp(p - 1.0, 0.0, 1.0), c.y); }
vec3 rgb2hsv(vec3 c) {
  vec4 p = mix(vec4(c.bg, -1.0, 2.0 / 3.0), vec4(c.gb, 0.0, -1.0 / 3.0), step(c.b, c.g));
  vec4 q = mix(vec4(p.xyw, c.r), vec4(c.r, p.yzx), step(p.x, c.r));
  float d = q.x - min(q.w, q.y);
  return vec3(abs(q.z + (q.w - q.y) / (6.0 * d + 1e-5)), d / (q.x + 1e-5), q.x);
}
vec2 mirrorUv(vec2 u) { return 1.0 - abs(1.0 - mod(u, 2.0)); }
vec4 T(vec2 u) { return texture2D(uTex, clamp(u, 0.0, 1.0)); }
vec4 M(vec2 u) { return texture2D(uTex, mirrorUv(u)); }
vec3 screen(vec3 a, vec3 b) { return 1.0 - (1.0 - a) * (1.0 - clamp(b, 0.0, 1.0)); }
// Lam mo dia 24 mau, r tinh theo ti le canh ngan
vec4 disc(vec2 uv, float r) {
  vec2 px = r * min(uRes.x, uRes.y) / uRes; vec4 s = T(uv); float a = hash(uv * uRes) * 0.6;
  for (int i = 1; i <= 24; i++) { float f = float(i); float t = f * 2.39996 + a; s += T(uv + px * sqrt(f / 24.0) * vec2(cos(t), sin(t))); }
  return s / 25.0;
}
