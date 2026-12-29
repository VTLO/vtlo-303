// The opening animation: the browser twin of android/engine/.../intro/Intro.kt.
// A sphere wearing the picture, cut into 54 jigsaw pieces, comes apart over two
// working diagrams. A click or a key skips it; reduced-motion users never see it.

const DURATION = 7, FADE = 0.6;
const TAB = [0.36, 0, 0.41, 0.06, 0.35, 0.14, 0.38, 0.21, 0.5, 0.24, 0.62, 0.21, 0.65, 0.14, 0.59, 0.06, 0.64, 0];
const clamp = (x, a = 0, b = 1) => Math.min(b, Math.max(a, x));
const ease = (x) => { const c = clamp(x); return c * c * (3 - 2 * c); };
const noise = (n) => { const v = Math.sin(n * 12.9898) * 43758.5453; return v - Math.floor(v); };
const normalize = (v) => { const l = Math.hypot(...v) || 1e-6; return v.map((c) => c / l); };

function earClip(p) {
  const cross = (o, a, b) => (a[0] - o[0]) * (b[1] - o[1]) - (a[1] - o[1]) * (b[0] - o[0]);
  const left = p.map((_, i) => i), out = [];
  for (let guard = 0; left.length > 3 && guard < 1000; guard++) {
    const n = left.length;
    let ear = -1;
    for (let k = 0; k < n && ear < 0; k++) {
      const a = left[(k + n - 1) % n], b = left[k], c = left[(k + 1) % n];
      if (cross(p[a], p[b], p[c]) > 1e-6 && !left.some((q) => q !== a && q !== b && q !== c &&
        cross(p[a], p[b], p[q]) >= 0 && cross(p[b], p[c], p[q]) >= 0 && cross(p[c], p[a], p[q]) >= 0)) ear = k;
    }
    if (ear < 0) break;
    out.push(left[(ear + n - 1) % n], left[ear], left[(ear + 1) % n]);
    left.splice(ear, 1);
  }
  if (left.length === 3) out.push(...left);
  return out;
}

function onSphere(face, s, t) {
  const a = Math.tan((s / 3 - 0.5) * Math.PI / 2), b = Math.tan((t / 3 - 0.5) * Math.PI / 2);
  return normalize([[a, b, 1], [-a, b, -1], [1, b, -a], [-1, b, a], [a, 1, -b], [a, -1, b]][face]);
}

function cut() {
  const out = [];
  for (let face = 0; face < 6; face++) for (let j = 0; j < 3; j++) for (let i = 0; i < 3; i++) {
    const id = face * 9 + j * 3 + i, poly = [];
    const edge = (x0, y0, x1, y1, inner, key) => {
      poly.push([x0, y0]);
      if (!inner) { poly.push([(x0 + x1) / 2, (y0 + y1) / 2]); return; }
      const vertical = x0 === x1, side = noise(key) < 0.5 ? -1 : 1;
      const forward = vertical ? y1 > y0 : x1 > x0, n = TAB.length / 2;
      for (let k = 0; k < n; k++) {
        const p = forward ? k : n - 1 - k, a = TAB[p * 2], b = TAB[p * 2 + 1] * side;
        poly.push(vertical ? [x0 + b, Math.min(y0, y1) + a] : [Math.min(x0, x1) + a, y0 + b]);
      }
    };
    edge(i, j, i + 1, j, j > 0, face * 100 + j * 10 + i);
    edge(i + 1, j, i + 1, j + 1, i < 2, face * 100 + 50 + j * 10 + i + 1);
    edge(i + 1, j + 1, i, j + 1, j < 2, face * 100 + (j + 1) * 10 + i);
    edge(i, j + 1, i, j, i > 0, face * 100 + 50 + j * 10 + i);

    const pts = poly.slice(), tris = [], mids = new Map();
    const mid = (a, b) => {
      const key = Math.min(a, b) * 100000 + Math.max(a, b);
      if (!mids.has(key)) { mids.set(key, pts.length); pts.push([(pts[a][0] + pts[b][0]) / 2, (pts[a][1] + pts[b][1]) / 2]); }
      return mids.get(key);
    };
    const add = (a, b, c, depth) => {
      const len = (p, q) => (pts[p][0] - pts[q][0]) ** 2 + (pts[p][1] - pts[q][1]) ** 2;
      const ab = len(a, b), bc = len(b, c), ca = len(c, a), longest = Math.max(ab, bc, ca);
      if (longest <= 0.16 || depth >= 6) { tris.push(a, b, c); return; }
      if (longest === ab) { const m = mid(a, b); add(a, m, c, depth + 1); add(m, b, c, depth + 1); }
      else if (longest === bc) { const m = mid(b, c); add(a, b, m, depth + 1); add(a, m, c, depth + 1); }
      else { const m = mid(c, a); add(a, b, m, depth + 1); add(m, b, c, depth + 1); }
    };
    const ears = earClip(poly);
    for (let k = 0; k < ears.length; k += 3) add(ears[k], ears[k + 1], ears[k + 2], 0);
    out.push({
      points: pts.map((p) => onSphere(face, p[0], p[1])), tris, rim: poly.length,
      center: onSphere(face, i + 0.5, j + 0.5),
      spin: normalize([noise(id + 1) - 0.5, noise(id + 2) - 0.5, noise(id + 3) - 0.5]),
      order: noise(id + 4),
    });
  }
  return out;
}

function pieces(cuts, t, w, h) {
  const radius = Math.min(w, h) * 0.4;
  const yaw = -0.7 * (1 - ease(t / 2.9)) + 0.5 * ease((t - 2.9) / 3);
  const pitch = 0.18 * Math.sin(t * 1.3) * (1 - ease((t - 1.4) / 1.4));
  const cy = Math.cos(yaw), sy = Math.sin(yaw), cp = Math.cos(pitch), sp = Math.sin(pitch);
  const view = (x, y, z) => { const x1 = x * cy + z * sy, z1 = -x * sy + z * cy; return [x1, y * cp - z1 * sp, y * sp + z1 * cp]; };
  const out = [];
  for (const c of cuts) {
    const arrive = 1 - ease((t - c.order * 0.4) / 1.3);
    const leave = ease((t - 2.9 - c.order * 0.7) / 1.9);
    const away = arrive * 1.7 + leave * 2.6, angle = arrive * 2.6 + leave * (2 + c.order * 3);
    const alpha = (1 - arrive * arrive) * (1 - ease((leave - 0.45) / 0.55));
    if (alpha <= 0.01) continue;
    const ca = Math.cos(angle), sa = Math.sin(angle), [ax, ay, az] = c.spin, m = c.center;
    const pos = c.points.map((p) => {
      const vx = p[0] - m[0], vy = p[1] - m[1], vz = p[2] - m[2], d = (ax * vx + ay * vy + az * vz) * (1 - ca);
      return view(
        m[0] * (1 + away) + vx * ca + (ay * vz - az * vy) * sa + ax * d,
        m[1] * (1 + away) + vy * ca + (az * vx - ax * vz) * sa + ay * d,
        m[2] * (1 + away) + vz * ca + (ax * vy - ay * vx) * sa + az * d);
    });
    const screen = pos.map((p) => { const k = 6 / Math.max(1.2, 6 - p[2]); return [w / 2 + p[0] * radius * k, h / 2 - p[1] * radius * k]; });
    const solid = away < 0.02, tris = [];
    let depth = 0;
    for (let k = 0; k < c.tris.length; k += 3) {
      const ids = [c.tris[k], c.tris[k + 1], c.tris[k + 2]], [p, q, r] = ids.map((i) => pos[i]);
      const ux = q[0] - p[0], uy = q[1] - p[1], uz = q[2] - p[2], vx = r[0] - p[0], vy = r[1] - p[1], vz = r[2] - p[2];
      let n = normalize([uy * vz - uz * vy, uz * vx - ux * vz, ux * vy - uy * vx]);
      const rest = view(...c.points[ids[0]]);
      if (solid && n[0] * rest[0] + n[1] * rest[1] + n[2] * rest[2] < 0) n = n.map((v) => -v);
      if (solid && n[2] < -0.05) continue;
      depth += (p[2] + q[2] + r[2]) / 3;
      tris.push({
        xy: ids.map((i) => screen[i]),
        uv: ids.map((i) => [clamp(0.5 + 0.5 * c.points[i][0]), clamp(0.5 - 0.5 * c.points[i][1])]),
        light: clamp(0.35 + 0.65 * Math.abs(n[2] * 0.8 - n[0] * 0.35 + n[1] * 0.45)),
      });
    }
    if (!tris.length) continue;
    const outline = [];
    let run = [];
    for (let k = 0; k <= c.rim; k++) {
      const id = k % c.rim;
      if (!solid || view(...c.points[id])[2] > 0.1) run.push(screen[id]);
      else { if (run.length > 1) outline.push(run); run = []; }
    }
    if (run.length > 1) outline.push(run);
    out.push({ tris, outline, alpha, depth: depth / tris.length });
  }
  return out.sort((a, b) => a.depth - b.depth);
}

// ── Diagrams ──
const INK = "232,228,220", ACCENT = "255,161,46", CYAN = "34,199,214";
const PATTERN = [1, 0, 0, 1, 0, 0, 1, 1, 0, 0, 1, 0, 1, 0, 1, 0];
const A = 46;
const FLOWS = [-104, -76, -52, -32, -16, -5, 5, 16, 32, 52, 76, 104].map((y0) => {
  const velocity = (x, y) => { const r2 = Math.max(x * x + y * y, A * A), k = A * A / (r2 * r2); return [1 - k * (x * x - y * y), -k * 2 * x * y]; };
  const path = [];
  let x = -185, y = y0;
  for (let n = 0; x < 185 && n < 2000; n++) {
    path.push([x, y]);
    const [u, v] = velocity(x, y), [u2, v2] = velocity(x + u * 2, y + v * 2);
    x += u2 * 4; y += v2 * 4;
  }
  return path;
});

function diagrams(g, t, w, h) {
  const shown = ease(t - 2.6);
  if (shown <= 0) return;
  const wide = w >= h, s = (wide ? Math.min(w / 2, h) : Math.min(w, h / 2)) / 400;
  const panel = (n, draw) => {
    g.save();
    g.translate((wide ? w * (0.25 + 0.5 * n) : w / 2) - 200 * s, (wide ? h / 2 : h * (0.25 + 0.5 * n)) - 200 * s);
    g.scale(s, s);
    draw();
    g.restore();
  };
  const color = (rgb, a = 1) => `rgba(${rgb},${a * shown})`;
  const line = (rgb, a, width, pts) => {
    g.strokeStyle = color(rgb, a); g.lineWidth = width; g.beginPath();
    pts.forEach((p, i) => (i ? g.lineTo(p[0], p[1]) : g.moveTo(p[0], p[1])));
    g.stroke();
  };
  const dot = (x, y, r, rgb) => { g.fillStyle = color(rgb); g.beginPath(); g.arc(x, y, r, 0, 2 * Math.PI); g.fill(); };
  const text = (str, x, y, size, rgb, a = 1) => { g.fillStyle = color(rgb, a); g.font = `bold ${size}px sans-serif`; g.fillText(str, x, y); };
  const circle = (cx, cy, r, rgb, a, width) => { g.strokeStyle = color(rgb, a); g.lineWidth = width; g.beginPath(); g.arc(cx, cy, r, 0, 2 * Math.PI); g.stroke(); };
  const ring = (n, f) => Array.from({ length: n + 1 }, (_, k) => f(k));

  panel(0, () => {
    const step = t * 138 * 4 / 60, turn = step / 16 * 2 * Math.PI, now = Math.floor(step) % 16;
    text("MECHANICAL RHYTHM → DIGITAL", 24, 30, 17, INK);
    const cx = 130, cy = 165;
    const lobe = (u) => (PATTERN[Math.floor(u) % 16] ? Math.sin((u % 1) * Math.PI) * 16 : 0);
    line(INK, 0.95, 2, ring(160, (k) => {
      const u = k / 10, q = u / 16 * 2 * Math.PI - turn - Math.PI / 2, r = 62 + lobe(u % 16);
      return [cx + r * Math.cos(q), cy + r * Math.sin(q)];
    }));
    for (let i = 0; i < 16; i++) {
      const q = i / 16 * 2 * Math.PI - turn - Math.PI / 2;
      line(INK, 0.25, 1, [[cx + 12 * Math.cos(q), cy + 12 * Math.sin(q)], [cx + 56 * Math.cos(q), cy + 56 * Math.sin(q)]]);
    }
    circle(cx, cy, 12, ACCENT, 1, 2.5);
    const tip = cy - 62 - lobe(step % 16);
    line(ACCENT, 1, 3, [[cx, tip], [cx, tip - 26]]);
    line(ACCENT, 1, 3, [[cx - 12, tip - 26], [cx + 12, tip - 26]]);
    dot(cx, tip, 4, ACCENT);
    const gx = 250, gy = 165;
    line(INK, 0.7, 1.5, ring(64, (k) => {
      const q = k / 64 * 2 * Math.PI + turn * 2, r = Math.floor(k / 4) % 2 ? 30 : 38;
      return [gx + r * Math.cos(q), gy + r * Math.sin(q)];
    }));
    circle(gx, gy, 8, INK, 0.7, 1.5);
    line(INK, 0.4, 1, [[cx + 80, cy], [gx - 40, cy]]);
    text("cam: 1 turn = 16 steps", 225, 100, 12, INK, 0.7);
    text("follower lift → gate", 225, 232, 12, INK, 0.7);
    const wave = [];
    PATTERN.forEach((on, i) => {
      const x = 24 + i * 22, top = on ? 272 : 304;
      wave.push([x, 304], [x, top], [x + 13, top], [x + 13, 304], [x + 22, 304]);
      line(i === now ? ACCENT : INK, on ? 1 : 0.3, i === now ? 9 : 7, [[x + 3, 330], [x + 13, 330]]);
      text(on ? "1" : "0", x + 4, 352, 12, i === now ? ACCENT : INK, 0.8);
    });
    line(CYAN, 1, 2, wave);
    const head = 24 + (step % 16) * 22;
    line(ACCENT, 0.9, 1.5, [[head, 262], [head, 338]]);
    text("Δt = 60 / (138 × 4) = 108.7 ms", 24, 380, 14, INK, 0.85);
  });

  panel(1, () => {
    text("FLUID MECHANICS · POTENTIAL FLOW", 24, 30, 17, INK);
    const cx = 200, cy = 195;
    FLOWS.forEach((path, n) => {
      const moved = path.map((p) => [p[0] + cx, p[1] + cy]);
      line(CYAN, 0.45, 1.2, moved);
      for (let k = 0; k < 5; k++) {
        const p = moved[Math.floor((t * 30 + k * moved.length / 5 + n * 7) % moved.length)];
        dot(p[0], p[1], 2.6, INK);
      }
    });
    circle(cx, cy, A, ACCENT, 1, 2.5);
    dot(cx - A, cy, 4, ACCENT);
    dot(cx + A, cy, 4, ACCENT);
    text("v = 0", cx - A - 40, cy + 4, 12, ACCENT);
    text("v = 2U", cx - 18, cy - A + 18, 12, ACCENT);
    text("U →", 24, 62, 14, CYAN);
    text("ψ = U (r − a²/r) sin θ", 24, 352, 15, INK, 0.9);
    text("p + ½ρv² = const  (Bernoulli)", 24, 376, 15, INK, 0.9);
  });
}

// One textured, shaded triangle written straight into the pixels: thousands of canvas clips are far too slow.
function fill(out, width, height, tri, k, texels, size, alpha) {
  const x0 = tri.xy[0][0] * k, y0 = tri.xy[0][1] * k, x1 = tri.xy[1][0] * k, y1 = tri.xy[1][1] * k, x2 = tri.xy[2][0] * k, y2 = tri.xy[2][1] * k;
  const area = (x1 - x0) * (y2 - y0) - (x2 - x0) * (y1 - y0);
  if (Math.abs(area) < 0.5) return;
  const left = Math.max(0, Math.floor(Math.min(x0, x1, x2))), right = Math.min(width - 1, Math.ceil(Math.max(x0, x1, x2)));
  const top = Math.max(0, Math.floor(Math.min(y0, y1, y2))), bottom = Math.min(height - 1, Math.ceil(Math.max(y0, y1, y2)));
  const [[u0, v0], [u1, v1], [u2, v2]] = tri.uv;
  const sheen = tri.light * tri.light * 0.13, gain = (1 - (1 - tri.light) * 0.85) * (1 - sheen), lift = sheen * 255;
  const inv = 1 / area, a = (alpha << 24) >>> 0;
  for (let y = top; y <= bottom; y++) {
    const py = y + 0.5;
    for (let x = left; x <= right; x++) {
      const px = x + 0.5;
      const b = ((px - x0) * (y2 - y0) - (x2 - x0) * (py - y0)) * inv;
      const c = ((x1 - x0) * (py - y0) - (px - x0) * (y1 - y0)) * inv;
      if (b < -0.01 || c < -0.01 || b + c > 1.01) continue;
      const u = clamp(u0 + b * (u1 - u0) + c * (u2 - u0)), v = clamp(v0 + b * (v1 - v0) + c * (v2 - v0));
      const t = texels[((v * (size - 1)) | 0) * size + ((u * (size - 1)) | 0)];
      // Pixels are ABGR in memory order on every current browser.
      out[y * width + x] = a | (((((t >> 16) & 255) * gain + lift) | 0) << 16) | (((((t >> 8) & 255) * gain + lift) | 0) << 8) | (((t & 255) * gain + lift) | 0);
    }
  }
}

function play(img) {
  const canvas = document.createElement("canvas");
  canvas.setAttribute("aria-hidden", "true");
  canvas.style.cssText = "position:fixed;inset:0;width:100%;height:100%;z-index:10000;cursor:pointer;touch-action:none";
  document.body.appendChild(canvas);
  const g = canvas.getContext("2d"), layer = document.createElement("canvas"), lg = layer.getContext("2d");
  const cuts = cut();
  layer.width = img.width;
  layer.height = img.height;
  lg.drawImage(img, 0, 0);
  const texels = new Uint32Array(lg.getImageData(0, 0, img.width, img.height).data.buffer);
  let start = null, pixels = null;
  const skip = () => { if (start !== null) start = Math.min(start, performance.now() - (DURATION - FADE) * 1000); };
  const end = () => { canvas.remove(); removeEventListener("keydown", onKey, true); };
  const onKey = (e) => { e.preventDefault(); e.stopPropagation(); skip(); };
  canvas.addEventListener("pointerdown", skip);
  addEventListener("keydown", onKey, true);
  const frame = (now) => {
    if (start === null) start = now;
    const t = (now - start) / 1000, w = innerWidth, h = innerHeight, ratio = Math.min(devicePixelRatio || 1, 2);
    if (t >= DURATION) { end(); return; }
    if (canvas.width !== Math.round(w * ratio) || canvas.height !== Math.round(h * ratio)) {
      canvas.width = Math.round(w * ratio);
      canvas.height = Math.round(h * ratio);
    }
    canvas.style.opacity = clamp((DURATION - t) / FADE);
    g.setTransform(ratio, 0, 0, ratio, 0, 0);
    g.fillStyle = "#070707";
    g.fillRect(0, 0, w, h);
    g.lineCap = g.lineJoin = "round";
    diagrams(g, t, w, h);
    // The pieces are drawn on a layer capped at 1100 px on its long side, then scaled onto the screen.
    const k = Math.min(ratio, 1100 / Math.max(w, h));
    if (!pixels || layer.width !== Math.round(w * k) || layer.height !== Math.round(h * k)) {
      layer.width = Math.round(w * k);
      layer.height = Math.round(h * k);
      pixels = lg.createImageData(layer.width, layer.height);
    }
    const out = new Uint32Array(pixels.data.buffer);
    out.fill(0);
    const list = pieces(cuts, t, w, h);
    for (const piece of list) {
      const alpha = Math.round(piece.alpha * 255);
      for (const tri of piece.tris) fill(out, layer.width, layer.height, tri, k, texels, img.width, alpha);
    }
    lg.putImageData(pixels, 0, 0);
    g.drawImage(layer, 0, 0, w, h);
    g.lineWidth = Math.min(w, h) / 600;
    for (const piece of list) {
      g.strokeStyle = `rgba(255,161,46,${0.5 * piece.alpha})`;
      for (const run of piece.outline) {
        g.beginPath();
        for (const [x, y] of run) g.lineTo(x, y);
        g.stroke();
      }
    }
    requestAnimationFrame(frame);
  };
  requestAnimationFrame(frame);
}

if (!matchMedia("(prefers-reduced-motion: reduce)").matches) {
  const img = new Image();
  img.onload = () => play(img);
  img.src = "assets/intro.jpg";
}
