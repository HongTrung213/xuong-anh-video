//@ glitch|Glitch|Nhiễu sóng|0.5
vec4 fx(vec2 uv) {
  float t = floor(uTime * 12.0); float on = step(0.35, hash(vec2(t, 3.0)));
  float row = floor(uv.y * 24.0); float h = hash(vec2(row, t));
  float dx = (h > 0.72 ? (hash(vec2(t, row + 9.0)) - 0.5) : 0.0) * 0.25 * uAmt * mix(0.35, 1.0, on);
  float s = 0.022 * uAmt; vec4 c = T(uv + vec2(dx, 0.0));
  return vec4(T(uv + vec2(dx + s, 0.0)).r, c.g, T(uv + vec2(dx - s, 0.0)).b, c.a);
}
//@ rgb|Tách màu RGB|Nhiễu sóng|0.4
vec4 fx(vec2 uv) {
  float a = uTime * 1.3; vec2 d = vec2(cos(a), sin(a) * 0.5) * 0.03 * uAmt; vec4 c = T(uv);
  return vec4(T(uv + d).r, c.g, T(uv - d).b, c.a);
}
//@ vhs|Băng VHS|Nhiễu sóng|0.6
vec4 fx(vec2 uv) {
  float w = (noise(vec2(uv.y * 40.0, uTime * 5.0)) - 0.5) * 0.012 * uAmt;
  float band = smoothstep(0.0, 0.04, abs(fract(uv.y + uTime * 0.13) - 0.5)); w += (1.0 - band) * 0.04 * uAmt;
  vec2 p = uv + vec2(w, 0.0); float s = 0.008 * uAmt; vec4 c = T(p);
  vec3 r = vec3(T(p + vec2(s, 0.0)).r, c.g, T(p - vec2(s, 0.002)).b);
  r += (hash(uv * uRes + fract(uTime) * 91.0) - 0.5) * 0.22 * uAmt; r *= 1.0 - 0.14 * uAmt * step(0.5, fract(uv.y * 240.0));
  r = mix(r, vec3(lum(r)), 0.2 * uAmt) + vec3(0.03, 0.0, 0.05) * uAmt; return vec4(r, c.a);
}
//@ crt|Màn hình CRT|Nhiễu sóng|0.6
vec4 fx(vec2 uv) {
  vec2 q = uv * 2.0 - 1.0; q *= 1.0 + dot(q.yx, q.yx) * 0.09 * uAmt; vec2 p = q * 0.5 + 0.5;
  float in_ = step(0.0, p.x) * step(p.x, 1.0) * step(0.0, p.y) * step(p.y, 1.0); vec4 c = T(p);
  float sl = 0.5 + 0.5 * sin(p.y * 260.0 * PI); c.rgb *= 1.0 - 0.4 * uAmt * sl;
  vec3 m = vec3(0.5) + 0.5 * cos(2.0 * PI * (p.x * 220.0 + vec3(0.0, 0.33, 0.67))); c.rgb *= mix(vec3(1.0), 0.65 + m * 0.75, uAmt);
  return vec4(c.rgb * in_ * (1.0 + 0.2 * uAmt), c.a);
}
//@ blocks|Vỡ khối|Nhiễu sóng|0.5
vec4 fx(vec2 uv) {
  vec2 g = floor(uv * vec2(16.0, 16.0 * uRes.y / uRes.x)); float t = floor(uTime * 8.0); float h = hash(g + t * 3.7);
  vec2 d = h > 1.0 - 0.4 * uAmt ? (hash2(g + t) - 0.5) * 0.3 * uAmt : vec2(0.0); vec4 c = T(uv + d);
  if (h > 1.0 - 0.08 * uAmt) c.rgb = c.brg; return c;
}
//@ pixel|Pixel|Nhiễu sóng|0.35
vec4 fx(vec2 uv) { float n = mix(220.0, 18.0, pow(uAmt, 0.5)); vec2 g = vec2(n, n * uRes.y / uRes.x); return T((floor(uv * g) + 0.5) / g); }
//@ blur|Làm mờ|Làm mờ|0.35
vec4 fx(vec2 uv) { return disc(uv, uAmt * 0.07); }
//@ zoomblur|Mờ phóng|Làm mờ|0.4
vec4 fx(vec2 uv) {
  vec4 s = vec4(0.0); vec2 d = uv - 0.5; float j = hash(uv * uRes);
  for (int i = 0; i < 20; i++) s += T(uv - d * (float(i) + j) / 20.0 * 0.35 * uAmt); return s / 20.0;
}
//@ motionblur|Mờ chuyển động|Làm mờ|0.4
vec4 fx(vec2 uv) { vec4 s = vec4(0.0); float j = hash(uv * uRes); for (int i = 0; i < 20; i++) s += M(uv + vec2(((float(i) + j) / 20.0 - 0.5) * 0.2 * uAmt, 0.0)); return s / 20.0; }
//@ tilt|Tilt-shift|Làm mờ|0.5
vec4 fx(vec2 uv) { float k = smoothstep(0.1, 0.42, abs(uv.y - 0.48)); vec4 c = disc(uv, 0.04 * uAmt * k); float l = lum(c.rgb); c.rgb = mix(vec3(l), c.rgb, 1.0 + 0.3 * uAmt); return c; }
//@ focus|Lấy nét giữa|Làm mờ|0.5
vec4 fx(vec2 uv) { vec2 q = (uv - 0.5) * uRes / min(uRes.x, uRes.y); return disc(uv, 0.05 * uAmt * smoothstep(0.22, 0.6, length(q))); }
//@ soft|Da mịn|Làm mờ|0.5
vec4 fx(vec2 uv) {
  vec4 c = T(uv); vec3 s = c.rgb; float w = 1.0; vec2 px = 0.012 * min(uRes.x, uRes.y) / uRes;
  for (int i = 1; i <= 24; i++) { float f = float(i), t = f * 2.39996; vec3 n = T(uv + px * sqrt(f / 24.0) * vec2(cos(t), sin(t))).rgb; float d = length(n - c.rgb); float k = exp(-d * d * 90.0); s += n * k; w += k; }
  return vec4(mix(c.rgb, s / w, uAmt), c.a);
}
//@ bloom|Phát sáng|Ánh sáng|0.5
vec4 fx(vec2 uv) {
  vec4 c = T(uv); vec3 s = vec3(0.0); vec2 px = 0.07 * min(uRes.x, uRes.y) / uRes;
  for (int i = 1; i <= 32; i++) { float f = float(i), t = f * 2.39996; vec3 n = T(uv + px * sqrt(f / 32.0) * vec2(cos(t), sin(t))).rgb; s += n * smoothstep(0.45, 0.95, lum(n)); }
  return vec4(screen(c.rgb, s / 32.0 * 1.6 * uAmt), c.a);
}
//@ dream|Mơ màng|Ánh sáng|0.5
vec4 fx(vec2 uv) { vec4 c = T(uv); vec3 b = disc(uv, 0.045).rgb; vec3 r = screen(c.rgb, b * 0.7); r = mix(r, r * vec3(1.05, 0.96, 1.04), 0.8); return vec4(mix(c.rgb, r, uAmt), c.a); }
//@ leak|Lọt sáng|Ánh sáng|0.6
vec4 fx(vec2 uv) {
  vec4 c = T(uv); float t = uTime * 0.35; float a = fbm(uv * 1.6 + vec2(t, -t * 0.6)); float e = smoothstep(0.55, 0.0, uv.x + 0.25 * sin(t * 2.0 + uv.y * 3.0)) + smoothstep(0.75, 1.1, uv.x + 0.2 * a);
  return vec4(screen(c.rgb, mix(vec3(1.0, 0.25, 0.08), vec3(1.0, 0.75, 0.25), a) * e * (0.4 + a) * 1.2 * uAmt), c.a);
}
//@ flare|Lóa ống kính|Ánh sáng|0.6
vec4 fx(vec2 uv) {
  vec4 c = T(uv); vec2 as = uRes / min(uRes.x, uRes.y); vec2 L = vec2(0.76 + 0.06 * sin(uTime * 0.5), 0.8); vec2 d = (uv - L) * as; float r = length(d);
  vec3 s = vec3(1.0, 0.85, 0.6) * 0.045 / (r * r + 0.03) + vec3(1.0, 0.7, 0.4) * 0.004 / (abs(d.y) + 0.012) * exp(-abs(d.x) * 2.0);
  for (int i = 1; i <= 5; i++) { float f = float(i); vec2 p = mix(L, vec2(1.0) - L, f * 0.24); float q = length((uv - p) * as); float R = 0.03 + 0.022 * f; s += hsv2rgb(vec3(f * 0.17, 0.6, 1.0)) * 0.16 * smoothstep(R, R - 0.02, q); }
  return vec4(screen(c.rgb, s * uAmt), c.a);
}
//@ rays|Tia nắng|Ánh sáng|0.6
vec4 fx(vec2 uv) {
  vec4 c = T(uv); vec2 L = vec2(0.7, 1.08); vec2 d = (L - uv) / 28.0; vec3 s = vec3(0.0); float j = hash(uv * uRes), w = 1.0;
  for (int i = 0; i < 28; i++) { vec3 n = T(uv + d * (float(i) + j)).rgb; s += n * smoothstep(0.5, 0.95, lum(n)) * w; w *= 0.95; }
  float a = atan(uv.x - L.x, L.y - uv.y); float b = noise(vec2(a * 14.0, uTime * 0.4)) * smoothstep(1.4, 0.0, distance(uv, L));
  return vec4(screen(c.rgb, (s / 14.0 + b * 0.55) * vec3(1.0, 0.86, 0.6) * uAmt), c.a);
}
//@ bokeh|Đốm sáng|Ánh sáng|0.6
vec4 fx(vec2 uv) {
  vec4 c = T(uv); vec2 p = uv * uRes / min(uRes.x, uRes.y); vec3 s = vec3(0.0);
  for (int k = 0; k < 2; k++) { float K = float(k); vec2 q = p * (3.0 + K * 2.0) + vec2(K * 7.0, uTime * (0.12 + 0.08 * K)); vec2 g = floor(q);
    for (int i = 0; i < 9; i++) { vec2 o = vec2(mod(float(i), 3.0) - 1.0, floor(float(i) / 3.0) - 1.0); vec2 h = hash2(g + o); float R = 0.18 + 0.32 * h.x; float r = length(q - g - o - h);
      s += hsv2rgb(vec3(0.05 + 0.12 * h.y, 0.55, 1.0)) * (smoothstep(R, R - 0.05, r) * 0.16 + smoothstep(0.05, 0.0, abs(r - R + 0.04)) * 0.1) * step(0.45, h.y) * (0.6 + 0.4 * sin(uTime * 1.5 + h.x * 20.0)); } }
  return vec4(screen(c.rgb, s * 3.2 * uAmt), c.a);
}
//@ prism|Lăng kính|Ánh sáng|0.5
vec4 fx(vec2 uv) {
  vec2 d = uv - 0.5; vec4 c = T(uv); vec3 s = vec3(0.0), w = vec3(0.0); for (int i = 0; i < 12; i++) { float f = float(i) / 11.0; vec3 k = clamp(vec3(1.5 - abs(f * 4.0 - 0.6), 1.5 - abs(f * 4.0 - 2.0), 1.5 - abs(f * 4.0 - 3.4)), 0.0, 1.0); s += T(uv - d * (f - 0.5) * 0.28 * uAmt).rgb * k; w += k; }
  return vec4(s / w, c.a);
}
//@ neon|Neon|Ánh sáng|0.7
vec4 fx(vec2 uv) {
  vec2 e = 1.6 * max(1.0, min(uRes.x, uRes.y) / 700.0) / uRes; vec4 c = T(uv);
  vec3 gx = T(uv + vec2(e.x, 0.0)).rgb - T(uv - vec2(e.x, 0.0)).rgb, gy = T(uv + vec2(0.0, e.y)).rgb - T(uv - vec2(0.0, e.y)).rgb;
  float g = smoothstep(0.06, 0.5, length(gx) + length(gy)); vec3 n = hsv2rgb(vec3(fract(0.5 + uv.x * 0.4 + uv.y * 0.3 + uTime * 0.08), 0.8, 1.0)) * g * 1.6;
  return vec4(mix(c.rgb, c.rgb * 0.18 + n, uAmt), c.a);
}
//@ snow|Tuyết rơi|Thời tiết|0.6
vec4 fx(vec2 uv) {
  vec4 c = T(uv); vec2 p = uv * uRes / min(uRes.x, uRes.y); float s = 0.0;
  for (int k = 0; k < 5; k++) { float K = float(k); float z = 5.0 + K * 3.5; vec2 q = p * z + vec2(sin(uTime * 0.6 + K * 2.0) * 0.6 + K * 3.1, uTime * (2.2 + 0.25 * K)); vec2 g = floor(q); vec2 h = hash2(g + K * 17.0); s += smoothstep(0.13, 0.03, length(fract(q) - 0.2 - 0.6 * h)) * step(0.4, hash(g + K)) * (1.0 - K * 0.13); }
  return vec4(mix(c.rgb, vec3(1.0), clamp(s, 0.0, 1.0) * min(1.0, uAmt * 1.4)) + 0.04 * uAmt, c.a);
}
//@ rain|Mưa|Thời tiết|0.6
vec4 fx(vec2 uv) {
  vec4 c = T(uv); vec2 p = uv * uRes / min(uRes.x, uRes.y); float s = 0.0; p.x += p.y * 0.12;
  for (int k = 0; k < 4; k++) { float K = float(k); vec2 q = p * vec2(26.0 + K * 14.0, 1.6 + K * 0.6); float col = floor(q.x); q.y += uTime * (4.5 + K) + hash(vec2(col, K)) * 9.0; vec2 f = fract(q); float h = hash(vec2(col, floor(q.y) + K * 5.0)); s += smoothstep(0.16, 0.0, abs(f.x - 0.5)) * smoothstep(0.0, 0.25, f.y) * smoothstep(0.42, 0.25, f.y) * step(0.55, h) * (0.65 - K * 0.1); }
  vec3 b = mix(c.rgb, vec3(lum(c.rgb)) * vec3(0.82, 0.92, 1.05), 0.45 * uAmt) * (1.0 - 0.15 * uAmt); return vec4(screen(b, vec3(0.85, 0.92, 1.0) * s * uAmt), c.a);
}
//@ fog|Sương mù|Thời tiết|0.5
vec4 fx(vec2 uv) { vec4 c = T(uv); float f = fbm(vec2(uv.x * 2.5 + uTime * 0.1, uv.y * 3.5 - uTime * 0.03)); f = smoothstep(0.2, 0.85, f + (0.55 - uv.y) * 0.5); return vec4(mix(c.rgb, vec3(0.86, 0.89, 0.93), f * uAmt), c.a); }
//@ sparkle|Lấp lánh|Thời tiết|0.7
vec4 fx(vec2 uv) {
  vec4 c = T(uv); vec2 p = uv * uRes / min(uRes.x, uRes.y); vec3 s = vec3(0.0);
  for (int k = 0; k < 3; k++) { float K = float(k); vec2 q = p * (4.0 + K * 3.0) + K * 5.3; vec2 g = floor(q); vec2 h = hash2(g + K); vec2 d = abs(fract(q) - 0.25 - 0.5 * h); float tw = pow(max(0.0, sin(uTime * (1.5 + 2.0 * h.x) + h.y * 40.0)), 4.0); s += vec3(1.0, 0.93, 0.75) * tw * step(0.45, h.y) * (0.006 / (d.x * d.y * 6.0 + 0.002) * smoothstep(0.24, 0.0, max(d.x, d.y))); }
  return vec4(screen(c.rgb, s * uAmt), c.a);
}
//@ ember|Tàn lửa|Thời tiết|0.6
vec4 fx(vec2 uv) {
  vec4 c = T(uv); vec2 p = uv * uRes / min(uRes.x, uRes.y); vec3 s = vec3(0.0);
  for (int k = 0; k < 4; k++) { float K = float(k); vec2 q = p * (5.0 + K * 3.0); q.y -= uTime * (1.2 + 0.4 * K); q.x += sin(q.y * 1.3 + K) * 0.4 + K * 2.7; vec2 g = floor(q); vec2 h = hash2(g + K * 3.0); float d = length(fract(q) - 0.2 - 0.6 * h); s += mix(vec3(1.0, 0.25, 0.05), vec3(1.0, 0.75, 0.25), h.x) * (smoothstep(0.07, 0.0, d) * 1.5 + smoothstep(0.2, 0.0, d) * 0.35) * step(0.55, h.y); }
  s += vec3(0.9, 0.25, 0.04) * smoothstep(0.55, 0.0, uv.y) * (0.25 + 0.35 * fbm(vec2(uv.x * 4.0, uv.y * 3.0 - uTime))); return vec4(screen(c.rgb, s * uAmt), c.a);
}
//@ fgrain|Hạt phim mịn|Phim và ống kính|0.5
vec4 fx(vec2 uv) {
  vec4 c = T(uv); vec2 p = uv * uRes / min(uRes.x, uRes.y) * 640.0 + floor(fract(uTime) * 24.0) * 17.3;
  float n = noise(p) * 0.6 + noise(p * 2.1 + 31.7) * 0.4 - 0.5, l = lum(c.rgb); return vec4(c.rgb + n * (0.35 + 0.65 * (1.0 - abs(l * 2.0 - 1.0))) * 0.5 * uAmt * c.a, c.a);
}
//@ cgrain|Hạt phim màu|Phim và ống kính|0.5
vec4 fx(vec2 uv) {
  vec4 c = T(uv); vec2 p = uv * uRes / min(uRes.x, uRes.y) * 420.0 + floor(fract(uTime) * 24.0) * 17.3; float l = lum(c.rgb);
  vec3 n = vec3(noise(p), noise(p + 91.7), noise(p + 203.1)) - 0.5; n = mix(vec3(dot(n, vec3(0.333))), n, 0.7); return vec4(c.rgb + n * (0.4 + 0.6 * (1.0 - l)) * 0.5 * uAmt * c.a, c.a);
}
//@ halation|Quầng đỏ halation|Phim và ống kính|0.6
vec4 fx(vec2 uv) {
  vec4 c = T(uv); vec2 px = min(uRes.x, uRes.y) / uRes; float a = 0.0, b = 0.0;
  for (int i = 1; i <= 36; i++) { float f = float(i), t = f * 2.39996; vec2 d = px * sqrt(f / 36.0) * vec2(cos(t), sin(t)); a += smoothstep(0.7, 1.0, lum(T(uv + d * 0.022).rgb)); b += smoothstep(0.7, 1.0, lum(T(uv + d * 0.06).rgb)); }
  return vec4(screen(c.rgb, (vec3(1.0, 0.26, 0.06) * a + vec3(0.8, 0.1, 0.03) * b) / 36.0 * 1.5 * uAmt * c.a), c.a);
}
//@ whitemist|Kính sương trắng|Phim và ống kính|0.5
vec4 fx(vec2 uv) {
  vec4 c = T(uv); vec2 px = min(uRes.x, uRes.y) / uRes; vec3 s = vec3(0.0);
  for (int i = 1; i <= 40; i++) { float f = float(i), t = f * 2.39996; vec3 n = T(uv + px * 0.11 * sqrt(f / 40.0) * vec2(cos(t), sin(t))).rgb; s += n * (0.35 + 0.65 * smoothstep(0.3, 0.9, lum(n))); }
  s /= 40.0; vec3 r = screen(c.rgb, s * 0.75); r = r * 0.93 + 0.05 * c.a; return vec4(mix(c.rgb, r, uAmt), c.a);
}
//@ blackmist|Kính sương đen|Phim và ống kính|0.5
vec4 fx(vec2 uv) {
  vec4 c = T(uv); vec2 px = min(uRes.x, uRes.y) / uRes; vec3 s = vec3(0.0);
  for (int i = 1; i <= 40; i++) { float f = float(i), t = f * 2.39996; vec3 n = T(uv + px * 0.09 * sqrt(f / 40.0) * vec2(cos(t), sin(t))).rgb; s += n * smoothstep(0.5, 0.95, lum(n)); }
  s /= 40.0; vec3 r = screen(c.rgb * 0.94, s * 1.25); return vec4(mix(c.rgb, r, uAmt), c.a);
}
//@ gnd|Lọc GND xám|Phim và ống kính|0.6
vec4 fx(vec2 uv) { vec4 c = T(uv); float y = 1.0 - uv.y, k = smoothstep(0.62, 0.3, y); return vec4(c.rgb * pow(2.0, -2.4 * uAmt * k), c.a); }
//@ gndblue|Lọc GND xanh|Phim và ống kính|0.6
vec4 fx(vec2 uv) { vec4 c = T(uv); float y = 1.0 - uv.y, k = smoothstep(0.62, 0.25, y) * uAmt; return vec4(c.rgb * mix(vec3(1.0), vec3(0.34, 0.55, 0.92), k), c.a); }
//@ gndsunset|Lọc GND hoàng hôn|Phim và ống kính|0.6
vec4 fx(vec2 uv) { vec4 c = T(uv); float y = 1.0 - uv.y, k = smoothstep(0.68, 0.25, y) * uAmt; return vec4(c.rgb * mix(vec3(1.0), mix(vec3(1.0, 0.62, 0.3), vec3(0.72, 0.36, 0.5), smoothstep(0.4, 0.0, y)), k), c.a); }
//@ gndlow|Lọc GND ngược|Phim và ống kính|0.5
vec4 fx(vec2 uv) { vec4 c = T(uv); float y = 1.0 - uv.y, k = smoothstep(0.42, 0.75, y); return vec4(c.rgb * pow(2.0, -2.4 * uAmt * k), c.a); }
//@ cpl|Kính phân cực|Phim và ống kính|0.5
vec4 fx(vec2 uv) {
  vec4 c = T(uv); vec3 h = rgb2hsv(clamp(c.rgb / max(c.a, 1e-4), 0.0, 1.0)); float a = h.x * 6.0, k = max(0.0, 1.0 - abs(a - 3.6) / 1.1) * smoothstep(0.08, 0.35, h.y), g = max(0.0, 1.0 - abs(a - 1.8) / 1.0);
  h.y = min(1.0, h.y * (1.0 + (k * 0.7 + g * 0.35) * uAmt)); h.z *= 1.0 - k * 0.42 * uAmt; return vec4(hsv2rgb(h) * c.a, c.a);
}
//@ star|Kính tia sao|Phim và ống kính|0.5
vec4 fx(vec2 uv) {
  vec4 c = T(uv); vec2 px = min(uRes.x, uRes.y) / uRes * 0.16; vec3 s = vec3(0.0);
  for (int i = 1; i <= 24; i++) { float f = float(i) / 24.0, w = (1.0 - f) * (1.0 - f); for (int j = 0; j < 4; j++) { float a = 0.785398 + 1.570796 * float(j); vec3 n = T(uv + px * f * vec2(cos(a), sin(a))).rgb; s += n * smoothstep(0.86, 1.0, lum(n)) * w; } }
  return vec4(screen(c.rgb, s / 14.0 * 2.0 * uAmt), c.a);
}
//@ ca|Viền màu ống kính|Phim và ống kính|0.4
vec4 fx(vec2 uv) { vec2 d = (uv - 0.5) * dot(uv - 0.5, uv - 0.5) * 0.09 * uAmt; vec4 c = T(uv); return vec4(T(uv - d).r, c.g, T(uv + d).b, c.a); }
//@ film|Phim cũ|Hoài cổ|0.6
vec4 fx(vec2 uv) {
  float t = floor(uTime * 16.0); vec2 p = uv + vec2(0.0, (hash(vec2(t, 1.0)) - 0.5) * 0.008 * uAmt); vec4 c = T(p); vec3 r = mix(c.rgb, lum(c.rgb) * vec3(1.08, 0.95, 0.74), uAmt);
  r *= 1.0 + (hash(vec2(t, 2.0)) - 0.5) * 0.18 * uAmt; r += (hash(uv * uRes + t) - 0.5) * 0.2 * uAmt;
  float x = hash(vec2(t, 5.0)); r += smoothstep(0.0012, 0.0, abs(uv.x - x)) * 0.35 * uAmt * step(0.5, hash(vec2(t, 6.0)));
  for (int i = 0; i < 4; i++) { vec2 h = hash2(vec2(t, float(i) * 3.0)); r *= 1.0 - 0.8 * uAmt * smoothstep(0.006, 0.002, length((uv - h) * uRes / uRes.y) - 0.004 * h.x) * step(0.5, h.y); }
  vec2 q = uv - 0.5; r *= 1.0 - dot(q, q) * 1.5 * uAmt; return vec4(r, c.a);
}
//@ polaroid|Ảnh lấy liền|Hoài cổ|0.7
vec4 fx(vec2 uv) {
  vec4 c = T(uv); vec3 r = pow(c.rgb, vec3(0.92, 0.98, 1.08)) * vec3(1.06, 1.0, 0.9) + vec3(0.05, 0.04, 0.06); vec2 as = uRes / min(uRes.x, uRes.y); float b = 0.05 * uAmt;
  vec2 lo = vec2(b) / as, hi = 1.0 - lo; lo.y *= 2.6; float in_ = step(lo.x, uv.x) * step(uv.x, hi.x) * step(lo.y, uv.y) * step(uv.y, hi.y); return vec4(mix(vec3(0.96, 0.95, 0.92), mix(c.rgb, r, uAmt), in_), c.a);
}
//@ dust|Bụi và xước|Hoài cổ|0.6
vec4 fx(vec2 uv) { vec4 c = T(uv); vec2 p = uv * uRes / min(uRes.x, uRes.y); float t = floor(uTime * 6.0); float s = smoothstep(0.71, 0.9, fbm(p * vec2(42.0, 3.0) + t * 5.1)) + smoothstep(0.78, 0.9, noise(p * 70.0 + t * 9.0)) * 0.7; return vec4(screen(c.rgb, vec3(s) * uAmt), c.a); }
//@ letterbox|Khung điện ảnh|Hoài cổ|0.6
vec4 fx(vec2 uv) { vec4 c = T(uv); c.rgb *= step(0.2 * uAmt, uv.y) * step(uv.y, 1.0 - 0.2 * uAmt); return c; }
//@ oil|Sơn dầu|Nghệ thuật|0.6
vec4 fx(vec2 uv) {
  vec2 px = (0.0015 + 0.004 * uAmt) * min(uRes.x, uRes.y) / uRes; vec3 best = vec3(0.0); float bv = 1e9;
  for (int q = 0; q < 4; q++) { vec2 sg = vec2(mod(float(q), 2.0) * 2.0 - 1.0, floor(float(q) / 2.0) * 2.0 - 1.0); vec3 m = vec3(0.0), s = vec3(0.0); for (int i = 0; i < 4; i++) for (int j = 0; j < 4; j++) { vec3 n = T(uv + vec2(float(i), float(j)) * sg * px * 0.7).rgb; m += n; s += n * n; } m /= 16.0; s = abs(s / 16.0 - m * m); float v = s.r + s.g + s.b; if (v < bv) { bv = v; best = m; } }
  return vec4(best, T(uv).a);
}
//@ sketch|Phác bút chì|Nghệ thuật|0.8
vec4 fx(vec2 uv) {
  vec4 c = T(uv); float l = lum(c.rgb); vec2 px = 0.008 * min(uRes.x, uRes.y) / uRes; float b = 0.0; for (int i = 1; i <= 20; i++) { float f = float(i), t = f * 2.39996; b += lum(T(uv + px * sqrt(f / 20.0) * vec2(cos(t), sin(t))).rgb); } b /= 20.0;
  float d = clamp(l / (b + 0.02), 0.0, 1.0); d = pow(d, 4.0); float h = noise(uv * uRes / min(uRes.x, uRes.y) * vec2(420.0, 60.0)); d *= mix(1.0, 0.75 + 0.35 * h, smoothstep(0.6, 0.1, l)); return vec4(mix(c.rgb, vec3(0.97, 0.96, 0.93) * d, uAmt), c.a);
}
//@ comic|Truyện tranh|Nghệ thuật|0.7
vec4 fx(vec2 uv) {
  vec4 c = T(uv); vec2 e = 1.5 * max(1.0, min(uRes.x, uRes.y) / 700.0) / uRes; float gx = lum(T(uv + vec2(e.x, 0.0)).rgb) - lum(T(uv - vec2(e.x, 0.0)).rgb), gy = lum(T(uv + vec2(0.0, e.y)).rgb) - lum(T(uv - vec2(0.0, e.y)).rgb);
  vec3 h = rgb2hsv(c.rgb); h.y = min(1.0, h.y * 1.5); h.z = floor(h.z * 5.0 + 0.6) / 5.0; vec3 r = hsv2rgb(h); vec2 p = uv * uRes / min(uRes.x, uRes.y) * 110.0; p = mat2(0.707, -0.707, 0.707, 0.707) * p; float dt = length(fract(p) - 0.5); r *= mix(1.0, 0.72, step(dt, 0.55 * (1.0 - lum(c.rgb))));
  r *= 1.0 - smoothstep(0.08, 0.22, length(vec2(gx, gy))); return vec4(mix(c.rgb, r, uAmt), c.a);
}
//@ halftone|Chấm in báo|Nghệ thuật|0.7
vec4 fx(vec2 uv) { vec4 c = T(uv); vec2 p = uv * uRes / min(uRes.x, uRes.y) * 90.0; p = mat2(0.866, -0.5, 0.5, 0.866) * p; float d = length(fract(p) - 0.5); float k = smoothstep(0.02, -0.06, d - 0.72 * sqrt(1.0 - lum(c.rgb))); return vec4(mix(c.rgb, mix(vec3(0.97, 0.95, 0.9), vec3(0.08), k), uAmt), c.a); }
//@ poster|Áp phích|Nghệ thuật|0.6
vec4 fx(vec2 uv) { vec4 c = disc(uv, 0.003); float n = mix(12.0, 3.0, uAmt); c.rgb = floor(c.rgb * n + 0.5) / n; return c; }
//@ hatch|Gạch chéo|Nghệ thuật|0.7
vec4 fx(vec2 uv) {
  vec4 c = T(uv); float l = lum(c.rgb); vec2 p = uv * uRes / min(uRes.x, uRes.y) * 130.0; p += noise(p * 0.15) * 1.5; float a = abs(fract((p.x + p.y) * 0.5) - 0.5), b = abs(fract((p.x - p.y) * 0.5) - 0.5), k = 1.0;
  if (l < 0.8) k *= smoothstep(0.05, 0.14, a); if (l < 0.55) k *= smoothstep(0.05, 0.14, b); if (l < 0.3) k *= smoothstep(0.05, 0.14, abs(fract(p.x * 0.7) - 0.5)); return vec4(mix(c.rgb, mix(vec3(0.12, 0.12, 0.2), vec3(0.97, 0.95, 0.9), k), uAmt), c.a);
}
//@ water|Màu nước|Nghệ thuật|0.6
vec4 fx(vec2 uv) { vec2 p = uv * uRes / min(uRes.x, uRes.y); vec2 d = vec2(fbm(p * 9.0), fbm(p * 9.0 + 40.0)) - 0.48; vec4 a = disc(uv + d * 0.05 * uAmt, 0.009 * uAmt); vec3 r = floor(a.rgb * 9.0 + 0.5) / 9.0; r = mix(a.rgb, r, 0.5); r = pow(r, vec3(0.8)); r *= 0.9 + 0.2 * fbm(p * 60.0); return vec4(mix(T(uv).rgb, r, min(1.0, uAmt * 1.6)), a.a); }
//@ emboss|Chạm nổi|Nghệ thuật|0.7
vec4 fx(vec2 uv) { vec4 c = T(uv); vec2 e = 1.5 * max(1.0, min(uRes.x, uRes.y) / 700.0) / uRes; float d = lum(T(uv + e * vec2(-1.0, 1.0)).rgb) - lum(T(uv + e * vec2(1.0, -1.0)).rgb); return vec4(mix(c.rgb, vec3(0.5 + d * 1.6), uAmt), c.a); }
//@ stained|Kính màu|Nghệ thuật|0.6
vec4 fx(vec2 uv) {
  float n = mix(60.0, 14.0, uAmt); vec2 as = uRes / min(uRes.x, uRes.y); vec2 p = uv * as * n, g = floor(p), bp = vec2(0.0); float a = 9.0, b = 9.0;
  for (int i = 0; i < 9; i++) { vec2 o = vec2(mod(float(i), 3.0) - 1.0, floor(float(i) / 3.0) - 1.0); vec2 q = g + o + hash2(g + o); float d = distance(p, q); if (d < a) { b = a; a = d; bp = q; } else if (d < b) b = d; } vec4 c = T(bp / as / n); c.rgb *= smoothstep(0.02, 0.1, b - a); return c;
}
//@ wave|Gợn sóng|Biến dạng|0.4
vec4 fx(vec2 uv) { return M(uv + vec2(sin(uv.y * 18.0 + uTime * 3.0), cos(uv.x * 14.0 + uTime * 2.4)) * 0.035 * uAmt); }
//@ ripple|Mặt nước|Biến dạng|0.5
vec4 fx(vec2 uv) { vec2 d = (uv - 0.5) * uRes / min(uRes.x, uRes.y); float r = length(d); float w = sin(r * 45.0 - uTime * 6.0) * 0.03 * uAmt * smoothstep(0.9, 0.0, r); vec4 c = M(uv + d / max(r, 1e-3) * w); c.rgb += w * 3.0 * c.a; return c; }
//@ swirl|Xoáy|Biến dạng|0.5
vec4 fx(vec2 uv) { vec2 as = uRes / min(uRes.x, uRes.y); vec2 d = (uv - 0.5) * as; float r = length(d); float a = uAmt * 5.0 * pow(max(0.0, 1.0 - r / 0.6), 2.0); return M(mat2(cos(a), sin(a), -sin(a), cos(a)) * d / as + 0.5); }
//@ fisheye|Mắt cá|Biến dạng|0.5
vec4 fx(vec2 uv) { vec2 d = uv - 0.5; float r2 = dot(d, d); return T(0.5 + d * (1.0 - 0.75 * uAmt + 1.5 * uAmt * r2)); }
//@ pinch|Bóp vào|Biến dạng|0.5
vec4 fx(vec2 uv) { vec2 as = uRes / min(uRes.x, uRes.y); vec2 d = (uv - 0.5) * as; float r = length(d); float k = 1.0 + uAmt * 1.6 * pow(max(0.0, 1.0 - r / 0.55), 2.0); return M(0.5 + d * k / as); }
//@ mirror|Gương đôi|Biến dạng|1
vec4 fx(vec2 uv) { vec4 a = T(uv), b = T(vec2(0.5 - abs(uv.x - 0.5), uv.y)); return mix(a, b, uAmt); }
//@ kaleido|Kính vạn hoa|Biến dạng|0.6
vec4 fx(vec2 uv) { vec2 as = uRes / min(uRes.x, uRes.y); vec2 d = (uv - 0.5) * as; float n = floor(mix(3.0, 10.0, uAmt)); float s = 2.0 * PI / n; float a = atan(d.y, d.x) + uTime * 0.2; a = abs(mod(a, s) - s * 0.5); return M(0.5 + vec2(cos(a), sin(a)) * length(d) / as); }
//@ grid|Chia ô|Biến dạng|0.4
vec4 fx(vec2 uv) { float n = 1.0 + floor(uAmt * 4.0 + 0.5); return T(fract(uv * n)); }
//@ glass|Kính sọc|Biến dạng|0.5
vec4 fx(vec2 uv) { float n = 26.0; float f = fract(uv.x * n) - 0.5; vec4 c = M(vec2(uv.x + f * 0.13 * uAmt, uv.y)); c.rgb *= 1.0 + 0.25 * uAmt * f; return c; }
//@ shake|Rung máy|Chuyển động|0.4
vec4 fx(vec2 uv) { float t = uTime * 9.0; vec2 o = vec2(noise(vec2(t, 1.0)), noise(vec2(t, 8.0))) - 0.5; float a = (noise(vec2(t, 20.0)) - 0.5) * 0.1 * uAmt; vec2 as = uRes / min(uRes.x, uRes.y); vec2 d = (uv - 0.5) * as * (1.0 - 0.12 * uAmt); return M(mat2(cos(a), sin(a), -sin(a), cos(a)) * d / as + 0.5 + o * 0.09 * uAmt); }
//@ pulse|Nhịp đập|Chuyển động|0.5
vec4 fx(vec2 uv) { float p = pow(1.0 - fract(uTime * 2.0), 3.0) * uAmt; vec2 d = uv - 0.5; vec4 c = T(0.5 + d * (1.0 - 0.2 * p)); c.r = T(0.5 + d * (1.0 - 0.28 * p)).r; c.b = T(0.5 + d * (1.0 - 0.12 * p)).b; return c; }
//@ strobe|Chớp sáng|Chuyển động|0.5
vec4 fx(vec2 uv) { vec4 c = T(uv); float p = pow(1.0 - fract(uTime * 1.5), 5.0); c.rgb = mix(c.rgb, vec3(1.0), p * uAmt); return c; }
//@ disco|Đèn sàn nhảy|Chuyển động|0.5
vec4 fx(vec2 uv) { vec4 c = T(uv); vec3 l = hsv2rgb(vec3(fract(floor(uTime * 3.0) * 0.27 + uv.x * 0.3), 0.85, 1.0)); return vec4(mix(c.rgb, screen(c.rgb * (0.4 + l), l * 0.25), uAmt), c.a); }
//@ ghost|Bóng ma|Chuyển động|0.5
vec4 fx(vec2 uv) { float a = uTime * 1.7; vec2 d = vec2(sin(a), cos(a * 0.8) * 0.4) * 0.09 * uAmt; vec4 c = T(uv); vec3 g = max(T(uv + d).rgb * vec3(0.5, 1.0, 1.0), T(uv - d).rgb * vec3(1.0, 0.5, 0.9)); return vec4(mix(c.rgb, max(c.rgb * 0.8, g * 0.85), 0.8), c.a); }
//@ negative|Âm bản|Màu đặc biệt|1
vec4 fx(vec2 uv) { vec4 c = T(uv); return vec4(mix(c.rgb, c.a - c.rgb, uAmt), c.a); }
//@ thermal|Ảnh nhiệt|Màu đặc biệt|1
vec4 fx(vec2 uv) { vec4 c = T(uv); float l = lum(c.rgb); vec3 h = l < 0.33 ? mix(vec3(0.03, 0.0, 0.2), vec3(0.55, 0.0, 0.6), l * 3.0) : l < 0.66 ? mix(vec3(0.55, 0.0, 0.6), vec3(1.0, 0.45, 0.05), (l - 0.33) * 3.0) : mix(vec3(1.0, 0.45, 0.05), vec3(1.0, 1.0, 0.75), (l - 0.66) * 3.0); return vec4(mix(c.rgb, h, uAmt), c.a); }
//@ night|Nhìn đêm|Màu đặc biệt|0.9
vec4 fx(vec2 uv) { vec4 c = T(uv); float l = pow(lum(c.rgb), 0.7); l += (hash(uv * uRes + fract(uTime) * 50.0) - 0.5) * 0.2; vec2 d = (uv - 0.5) * uRes / min(uRes.x, uRes.y); l *= smoothstep(0.85, 0.35, length(d)) * (0.92 + 0.08 * sin(uv.y * 700.0)); return vec4(mix(c.rgb, vec3(0.15, 1.0, 0.3) * l, uAmt), c.a); }
//@ duotone|Hai tông|Màu đặc biệt|0.9
vec4 fx(vec2 uv) { vec4 c = T(uv); return vec4(mix(c.rgb, mix(vec3(0.12, 0.06, 0.42), vec3(1.0, 0.62, 0.42), smoothstep(0.05, 0.9, lum(c.rgb))), uAmt), c.a); }
//@ ink|Đen trắng gắt|Màu đặc biệt|1
vec4 fx(vec2 uv) { vec4 c = T(uv); return vec4(mix(c.rgb, vec3(smoothstep(0.42, 0.5, lum(c.rgb))), uAmt), c.a); }
//@ redpop|Giữ màu đỏ|Màu đặc biệt|1
vec4 fx(vec2 uv) { vec4 c = T(uv); vec3 h = rgb2hsv(c.rgb); float d = abs(fract(h.x + 0.5) - 0.5); float k = smoothstep(0.09, 0.05, d) * smoothstep(0.25, 0.45, h.y); return vec4(mix(c.rgb, mix(vec3(lum(c.rgb)), c.rgb, k), uAmt), c.a); }
//@ holo|Ánh cầu vồng|Màu đặc biệt|0.5
vec4 fx(vec2 uv) { vec4 c = T(uv); float l = lum(c.rgb); vec3 h = hsv2rgb(vec3(fract(l * 1.5 + uv.x * 0.6 + uv.y * 0.4 + uTime * 0.1), 0.6, 1.0)); return vec4(mix(c.rgb, screen(c.rgb * 0.85, h * 0.55), uAmt), c.a); }
