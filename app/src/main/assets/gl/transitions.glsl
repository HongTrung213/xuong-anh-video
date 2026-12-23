//@ fade|Hòa tan
vec4 tr(vec2 uv, float p) { return mix(A(uv), B(uv), p); }
//@ black|Qua màn đen
vec4 tr(vec2 uv, float p) { vec4 k = vec4(0.0, 0.0, 0.0, 1.0); return p < 0.5 ? mix(A(uv), k, p * 2.0) : mix(k, B(uv), p * 2.0 - 1.0); }
//@ flash|Chớp trắng
vec4 tr(vec2 uv, float p) { vec4 c = mix(A(uv), B(uv), smoothstep(0.3, 0.5, p)); return mix(c, vec4(1.0), sin(p * PI)); }
//@ left|Đẩy sang trái
vec4 tr(vec2 uv, float p) { float x = uv.x + p; return x < 1.0 ? A(vec2(x, uv.y)) : B(vec2(x - 1.0, uv.y)); }
//@ up|Đẩy lên trên
vec4 tr(vec2 uv, float p) { float y = uv.y - p; return y > 0.0 ? A(vec2(uv.x, y)) : B(vec2(uv.x, y + 1.0)); }
//@ wipe|Quét ngang
vec4 tr(vec2 uv, float p) { return mix(A(uv), B(uv), smoothstep(0.0, 0.08, p * 1.08 - uv.x)); }
//@ circle|Vòng tròn mở
vec4 tr(vec2 uv, float p) { vec2 as = uRes / min(uRes.x, uRes.y); return mix(A(uv), B(uv), smoothstep(0.0, 0.03, p * (length(as) * 0.5 + 0.03) - length((uv - 0.5) * as))); }
//@ zoom|Phóng xuyên
vec4 tr(vec2 uv, float p) {
  vec2 d = uv - 0.5; vec4 a = vec4(0.0), b = vec4(0.0); float bl = sin(p * PI) * 0.3; for (int i = 0; i < 10; i++) { float f = float(i) / 10.0 * bl; a += A(0.5 + d * (1.0 - p * 0.7) * (1.0 - f)); b += B(0.5 + d * (1.0 + (1.0 - p) * 0.6) * (1.0 - f)); } return mix(a, b, smoothstep(0.35, 0.65, p)) / 10.0;
}
//@ whip|Lướt nhanh
vec4 tr(vec2 uv, float p) {
  vec4 s = vec4(0.0); float bl = sin(p * PI) * 0.35; for (int i = 0; i < 14; i++) { float x = uv.x + p + (float(i) / 14.0 - 0.5) * bl; s += x < 1.0 ? A(vec2(max(x, 0.0), uv.y)) : B(vec2(min(x - 1.0, 1.0), uv.y)); } return s / 14.0;
}
//@ spin|Xoay tròn
vec4 tr(vec2 uv, float p) {
  vec2 as = uRes / min(uRes.x, uRes.y); vec2 d = (uv - 0.5) * as; vec4 a = vec4(0.0), b = vec4(0.0); float bl = sin(p * PI) * 0.5;
  for (int i = 0; i < 12; i++) { float f = (float(i) / 12.0 - 0.5) * bl; float r = p * PI + f, q = (p - 1.0) * PI + f; a += A(mat2(cos(r), sin(r), -sin(r), cos(r)) * d / as + 0.5); b += B(mat2(cos(q), sin(q), -sin(q), cos(q)) * d / as + 0.5); } return mix(a, b, smoothstep(0.4, 0.6, p)) / 12.0;
}
//@ blurx|Nhòe mềm
vec4 tr(vec2 uv, float p) { vec4 a = vec4(0.0), b = vec4(0.0); vec2 px = sin(p * PI) * 0.08 * min(uRes.x, uRes.y) / uRes; float j = hash(uv * uRes) * 0.7; for (int i = 0; i < 20; i++) { float f = float(i), t = f * 2.39996 + j; vec2 o = px * sqrt(f / 20.0) * vec2(cos(t), sin(t)); a += A(uv + o); b += B(uv + o); } return mix(a, b, smoothstep(0.25, 0.75, p)) / 20.0; }
//@ glitchx|Glitch
vec4 tr(vec2 uv, float p) {
  float k = sin(p * PI), t = floor(p * 14.0); float dx = (hash(vec2(floor(uv.y * 20.0), t)) - 0.5) * 0.35 * k * step(0.5, hash(vec2(floor(uv.y * 20.0), t + 4.0))); float s = 0.03 * k; vec2 q = uv + vec2(dx, 0.0); float w = step(hash(vec2(floor(uv.y * 9.0), t)), p);
  vec4 a = vec4(A(q + vec2(s, 0.0)).r, A(q).g, A(q - vec2(s, 0.0)).b, 1.0), b = vec4(B(q + vec2(s, 0.0)).r, B(q).g, B(q - vec2(s, 0.0)).b, 1.0); return mix(a, b, w);
}
//@ pixelx|Vỡ pixel
vec4 tr(vec2 uv, float p) { float k = 1.0 - abs(p * 2.0 - 1.0); float n = mix(160.0, 12.0, sqrt(k)); vec2 g = vec2(n, n * uRes.y / uRes.x); vec2 q = k > 0.02 ? (floor(uv * g) + 0.5) / g : uv; return p < 0.5 ? A(q) : B(q); }
//@ blinds|Rèm cửa
vec4 tr(vec2 uv, float p) { return mix(A(uv), B(uv), step(fract(uv.y * 9.0), p)); }
//@ tiles|Lật ô vuông
vec4 tr(vec2 uv, float p) { vec2 g = vec2(8.0, ceil(8.0 * uRes.y / uRes.x)); float h = hash(floor(uv * g)); return mix(A(uv), B(uv), smoothstep(0.0, 0.25, p * 1.25 - h)); }
//@ burn|Cháy giấy
vec4 tr(vec2 uv, float p) { float n = fbm(uv * uRes / min(uRes.x, uRes.y) * 4.0) * 1.15; float d = p * 1.2 - 0.1 - n; vec4 c = mix(A(uv), B(uv), step(0.0, d)); float e = smoothstep(0.07, 0.0, abs(d)) * step(0.001, p) * step(p, 0.999); c.rgb = screen(c.rgb, vec3(1.0, 0.45, 0.1) * e); return c; }
//@ ripplex|Sóng nước
vec4 tr(vec2 uv, float p) { vec2 d = uv - 0.5; float r = length(d); vec2 o = d / max(r, 1e-3) * sin(r * 40.0 - p * 18.0) * 0.05 * sin(p * PI); return mix(A(uv + o), B(uv + o), smoothstep(0.2, 0.8, p)); }
//@ heart|Trái tim
vec4 tr(vec2 uv, float p) { vec2 q = (uv - vec2(0.5, 0.47)) * uRes / min(uRes.x, uRes.y) / max(p * p * 2.6, 1e-3); q.y -= sqrt(abs(q.x)) * 0.45; return mix(A(uv), B(uv), p <= 0.0 ? 0.0 : max(step(length(q), 0.5), step(0.98, p))); }
