import * as THREE from 'three';
import { RoundedBoxGeometry } from 'three/addons/geometries/RoundedBoxGeometry.js';
import { makeTurntable, makeMixer, makeWave, audio, rng, ease, easeOut, easeInOut, lerp, clamp01, M, CYAN, ORANGE, GREEN, AMBER, setGlow, lines2, recordLines } from './lib.js';

const TAU = Math.PI * 2;
const V = (x, y, z) => new THREE.Vector3(x, y, z);

// ─── Tonearm placement: the yaw that puts the stylus at a radius of the record ───
function tipWorld(T, yaw) {
  const p = V(0.075, 0, 0.965).applyAxisAngle(V(0, 1, 0), yaw);
  return V(0.6 + p.x, 0, -0.42 + p.z);
}
export function yawForRadius(T, rho) {
  const c = V(-0.28, 0, 0.02);
  let lo = -1.6, hi = 0.2; // the radius grows with yaw towards the park position
  const f = (y) => tipWorld(T, y).distanceTo(c) - rho;
  for (let i = 0; i < 50; i++) { const m = (lo + hi) / 2; if (f(m) > 0) hi = m; else lo = m; if (f(lo) < 0 && f(hi) > 0) { /* bracket kept */ } }
  return (lo + hi) / 2;
}
function armAt(T, rho, lift = 0) { T.armPivot.rotation.y = yawForRadius(T, rho); T.armPivot.rotation.z = lift; }
const PARK_YAW = 0.12;

function dust(scene, count = 220, seed = 3, spread = [8, 3, 5]) {
  const r = rng(seed); const pos = new Float32Array(count * 3); const base = [];
  for (let i = 0; i < count; i++) base.push([(r() - 0.5) * spread[0], r() * spread[1], (r() - 0.5) * spread[2], 0.05 + r() * 0.12, r() * TAU]);
  const geo = new THREE.BufferGeometry(); geo.setAttribute('position', new THREE.BufferAttribute(pos, 3));
  const pts = new THREE.Points(geo, new THREE.PointsMaterial({ color: 0xbfd8ff, size: 0.012, transparent: true, opacity: 0.55, blending: THREE.AdditiveBlending, depthWrite: false }));
  scene.add(pts);
  return (t, period) => {
    for (let i = 0; i < count; i++) { const b = base[i]; const y = ((b[1] + t * b[3] * (period ? 1 : 1)) % spread[1]);
      pos[i * 3] = b[0] + Math.sin(t * 0.5 + b[4]) * 0.08; pos[i * 3 + 1] = y; pos[i * 3 + 2] = b[2]; }
    geo.attributes.position.needsUpdate = true;
  };
}

export const SCENES = {};

// ═══ Banner: two decks, a mixer, waveforms, 8 s loop ═══
SCENES.banner = {
  duration: 8, fps: 30, bloom: 0.62,
  setup({ scene, camera, lights, W, H }) {
    camera.fov = 24; camera.updateProjectionMatrix();
    const A = makeTurntable({ color: CYAN }), B = makeTurntable({ color: ORANGE });
    A.group.position.set(-2.05, 0, 0); B.group.position.set(2.05, 0, 0); B.group.scale.x = -1;
    scene.add(A.group, B.group);
    const X = makeMixer(); X.group.position.set(0, 0, 0.02); X.group.scale.setScalar(0.92); scene.add(X.group);
    const wA = makeWave(90, CYAN, 3.2), wB = makeWave(90, ORANGE, 3.2);
    wA.mesh.position.set(-2.0, 0.0, 1.0); wB.mesh.position.set(2.0, 0.0, 1.0); scene.add(wA.mesh, wB.mesh);
    const dustFn = dust(scene);
    const yawIn = yawForRadius(A, 0.30), yawOut = yawForRadius(A, 0.22);
    return { frame(t) {
      const u = t / 8;
      const spin = -TAU * 4 * u;
      A.spin(spin); B.spin(spin * 1.0);
      A.armPivot.rotation.y = lerp(yawIn, yawOut, 0.5 + 0.5 * Math.sin(TAU * u)); B.armPivot.rotation.y = lerp(yawIn, yawOut, 0.5 - 0.5 * Math.sin(TAU * u));
      A.sliderCap.position.z = Math.sin(TAU * u) * 0.04; B.sliderCap.position.z = -Math.sin(TAU * u * 2) * 0.05;
      const beat = u * 16; // 120 BPM over 8 s
      for (let i = 0; i < 90; i++) {
        const a = audio(beat, (i - 45) * 0.06), b = audio(beat * 1.0 + 0.5, (i - 45) * 0.06);
        const dim = 1 - Math.abs(i - 45) / 60;
        wA.set(i, 0.04 + a.amp * 0.34 * dim, a.hi); wB.set(i, 0.04 + b.amp * 0.34 * dim, b.hi);
      }
      wA.done(); wB.done();
      const k = audio(beat, 0).lo;
      X.knobs.forEach((kn, i) => { kn.knob.rotation.y = Math.sin(TAU * (u + i * 0.07)) * 1.7; });
      X.faders.forEach((f, i) => { if (f.horizontal) f.cap.position.x = Math.sin(TAU * u) * 0.28; else f.cap.position.z = f.z + Math.sin(TAU * u + i) * 0.08; });
      X.setMeter(0, audio(beat, 0).amp * 0.95); X.setMeter(1, audio(beat + 0.5, 0).amp * 0.95);
      lights.rimA.intensity = 5 + k * 4; lights.rimB.intensity = 5 + audio(beat + 0.5, 0).lo * 4;
      camera.position.set(0.9 * Math.sin(TAU * u), 2.75, 5.0); camera.lookAt(0, 0.12, 0.25);
      dustFn(t);
    } };
  },
};

// ═══ Anatomy: the turntable taken apart and put back, 14 s ═══
SCENES.anatomy = {
  duration: 14, fps: 30, bloom: 0.5, line: 1.7, ortho: 9, slots: 12,
  setup({ scene, camera, lights, callout }) {
    camera.fov = 34; camera.updateProjectionMatrix();
    const T = makeTurntable({ color: CYAN, cover: false });
    T.group.position.y = 1.0; scene.add(T.group);
    const P = T.parts;
    const parts = [
      { o: P.record, off: V(0, 0.9, 0), at: 0.08 },
      { o: P.mat, off: V(0, 0.66, 0), at: 0.16 },
      { o: P.platter, off: V(0, 0.42, 0), at: 0.24 },
      { o: P.arm, off: V(0.55, 0.7, -0.1), at: 0.32 },
      { o: P.slider, off: V(0.6, 0.45, 0.1), at: 0.4 },
      { o: P.motor, off: V(0, -0.5, 0), at: 0.5 },
      { o: P.pcb, off: V(0.3, -0.85, 0.3), at: 0.58 },
    ];
    P.feet.forEach((f, i) => parts.push({ o: f, off: V(Math.sign(f.position.x) * 0.3, -1.2, Math.sign(f.position.z) * 0.3), at: 0.66 + i * 0.03 }));
    parts.forEach((p) => p.home = p.o.position.clone());
    // Dotted assembly lines from each part's place to where it hangs.
    parts.forEach((p) => { p.dash = lines2(new Float32Array([0, 0, 0, 0, 1, 0]), 1.3, { dashed: true, dash: 0.035, gap: 0.03, opacity: 0.85 }); T.group.add(p.dash); });
    const dustFn = () => {};
    const yawIn = yawForRadius(T, 0.3), yawOut = yawForRadius(T, 0.2);
    const tmp = new THREE.Vector3();
    return { frame(t) {
      const apart = easeInOut((t - 1.5) / 2.5) * (1 - easeInOut((t - 10) / 2.5));
      parts.forEach((p) => {
        const e = clamp01((apart - p.at * 0.5) / (1 - p.at * 0.5 + 0.0001));
        p.o.position.copy(p.home).addScaledVector(p.off, ease(e));
        const a = p.home, b = p.o.position;
        p.dash.geometry.setPositions(new Float32Array([a.x, a.y, a.z, b.x, b.y, b.z])); p.dash.computeLineDistances();
        p.dash.visible = ease(e) > 0.02; p.dash.material.opacity = 0.85 * clamp01(ease(e) * 3);
      });
      T.spin(-TAU * 0.5 * t);
      const playing = 1 - apart;
      T.armPivot.rotation.y = lerp(PARK_YAW, lerp(yawIn, yawOut, 0.5 + 0.5 * Math.sin(t * 0.8)), ease(clamp01(playing * 1.4 - 0.2)));
      T.armPivot.rotation.z = (1 - ease(clamp01(playing * 1.4 - 0.2))) * 0.05;
      T.sliderCap.position.z = Math.sin(t * 0.9) * 0.05;
      // Call-outs, one after another while the machine hangs apart.
      parts.forEach((p, i) => {
        const t0 = 3.4 + i * 0.5; const a = clamp01((t - t0) / 0.4) * (1 - clamp01((t - 10.3) / 0.8));
        p.o.getWorldPosition(tmp); callout(i, tmp.clone(), a, i);
      });
      const az = 0.62 + 0.12 * Math.sin(t / 14 * TAU), el = 0.52;
      const dist = 7.5;
      camera.position.set(dist * Math.cos(el) * Math.sin(az), 1.0 + 0.2 + dist * Math.sin(el), dist * Math.cos(el) * Math.cos(az));
      camera.lookAt(0, 1.0 + 0.15, 0);
    } };
  },
};

// ═══ Scratch: a finger stops the record, the waveform follows the hand, 10 s loop ═══
SCENES.scratch = {
  duration: 10, fps: 30, bloom: 0.6,
  setup({ scene, camera, lights }) {
    camera.fov = 32; camera.updateProjectionMatrix();
    const T = makeTurntable({ color: CYAN });
    T.group.position.set(0.28, 0, -0.02); scene.add(T.group);
    const W = makeWave(120, CYAN, 2.4, 0.06); W.mesh.position.set(0, 0.62, -0.45); scene.add(W.mesh);
    // The playhead: a thin glowing plane across the ribbon.
    const head = new THREE.Mesh(new THREE.BoxGeometry(0.006, 0.34, 0.12), M.glow(0xffffff, 1.6)); head.position.set(0, 0.8, -0.45); scene.add(head);
    // The finger: a ring of light on the record where the hand holds it.
    const ring = new THREE.Mesh(new THREE.TorusGeometry(0.06, 0.006, 12, 48), M.glow(0xffd9a0, 4)); ring.rotation.x = Math.PI / 2; scene.add(ring);
    const pad = new THREE.Mesh(new THREE.SphereGeometry(0.035, 24, 16), new THREE.MeshPhysicalMaterial({ color: 0xe8b79a, roughness: 0.5, emissive: 0x552211, emissiveIntensity: 0.4, clearcoat: 0.4 })); scene.add(pad);
    const spark = new THREE.Points(new THREE.BufferGeometry(), new THREE.PointsMaterial({ color: 0xfff1c0, size: 0.02, blending: THREE.AdditiveBlending, transparent: true, depthWrite: false }));
    const sp = new Float32Array(60 * 3); spark.geometry.setAttribute('position', new THREE.BufferAttribute(sp, 3)); scene.add(spark);
    const dustFn = dust(scene, 140, 4, [6, 3, 5]);
    // Simulate the record's angle in revolutions over the loop so that it ends where it began.
    const N = 2400, dt = 10 / N, rev = new Float32Array(N + 1), vel = new Float32Array(N + 1), touch = new Float32Array(N + 1);
    const w0 = 0.55; // 33 1/3 rpm, in revolutions per second
    let th = 0, w = w0;
    for (let i = 0; i <= N; i++) {
      const t = i * dt;
      const held = clamp01((t - 1.5) / 0.35) * (1 - clamp01((t - 6.6) / 0.4)); touch[i] = held;
      let target = w0;
      if (t > 2.0 && t < 6.6) { // hand: back and forth, faster and faster, then a short flick
        const s = t - 2.0; const f = 1.2 + s * 0.45; target = 0.62 * Math.cos(TAU * (1.2 * s + 0.225 * s * s)) * 2.2 * (1 - 0.15 * Math.sin(s));
      } else if (held > 0.99) target = 0;
      if (held > 0.5) w += (target - w) * Math.min(1, dt * 28); else w += (w0 - w) * Math.min(1, dt * 5);
      th += w * dt; rev[i] = th; vel[i] = w;
    }
    // Close the loop: spread the leftover over the last two seconds.
    const missing = Math.round(rev[N] - 0) - rev[N];
    for (let i = 0; i <= N; i++) rev[i] += missing * clamp01(((i * dt) - 8) / 2);
    const R = new THREE.Vector3(0.28 - 0.28 + 0.02, 0, 0);
    const yawIn = yawForRadius(T, 0.33);
    return { frame(t) {
      const i = Math.min(N, Math.floor(t / dt)); const th = rev[i], w = vel[i], held = touch[i];
      T.spin(-TAU * th);
      T.armPivot.rotation.y = yawIn; T.armPivot.rotation.z = 0;
      // The ribbon moves with the record: four beats of music per turn.
      const off = th * 4;
      for (let k = 0; k < 120; k++) {
        const a = audio(off + 8, (k - 60) * 0.075);
        const near = Math.exp(-Math.pow((k - 60) / 16, 2));
        W.set(k, 0.04 + a.amp * 0.4 * (0.35 + 0.65 * near), clamp01(a.hi + Math.abs(w) * 0.3 * near));
      }
      W.done();
      // Finger on the record's right-front edge.
      const fx = 0.28 * 0 + 0.28 - 0.28 + 0.02 + 0.3, fz = 0.3;
      pad.position.set(-0.0 + 0.3 + 0.28 - 0.28, 0.28 - 0.01 + (1 - held) * 0.35, 0.2); ring.position.set(0.3, 0.255, 0.2);
      pad.position.set(0.3, 0.262 + (1 - held) * 0.4, 0.2);
      ring.scale.setScalar(0.6 + 0.4 * held + 0.15 * Math.sin(t * 9) * held); setGlow(ring, 4 * held);
      pad.visible = held > 0.01;
      // Sparks at the stylus scale with the speed of the hand.
      const tip = new THREE.Vector3(); T.armHead.getWorldPosition(tip);
      const r = rng(Math.floor(t * 60));
      for (let k = 0; k < 60; k++) { const a = r() * TAU, d = r() * 0.05 * Math.min(1, Math.abs(w) * 1.4); sp[k * 3] = tip.x + Math.cos(a) * d; sp[k * 3 + 1] = tip.y - 0.045 + r() * 0.04 * Math.abs(w); sp[k * 3 + 2] = tip.z + Math.sin(a) * d; }
      spark.geometry.attributes.position.needsUpdate = true; spark.material.opacity = Math.min(1, Math.abs(w) * 0.9);
      setGlow(head, 1.2 + Math.abs(w) * 1.6);
      lights.rimA.intensity = 5 + Math.abs(w) * 4;
      camera.position.set(1.5 + 0.25 * Math.sin(t / 10 * TAU), 2.1, 2.6); camera.lookAt(0.05, 0.36, -0.1);
      dustFn(t);
    } };
  },
};


// ═══ BPM sync: two tempos drift apart, the pitch fader brings them together, the beats lock, 12 s ═══
SCENES.bpmsync = {
  duration: 12, fps: 30, bloom: 0.7,
  setup({ scene, camera, lights }) {
    camera.fov = 30; camera.updateProjectionMatrix();
    const A = makeTurntable({ color: CYAN }), B = makeTurntable({ color: ORANGE });
    A.group.position.set(-1.45, 0, 0); B.group.position.set(1.45, 0, 0); scene.add(A.group, B.group);
    const RAIL = 1.9, Y = 1.05;
    const rails = [], balls = [], marks = [];
    [[-1.45, CYAN], [1.45, ORANGE]].forEach(([x, c], di) => {
      const rail = new THREE.Mesh(new THREE.CylinderGeometry(0.008, 0.008, RAIL, 12), M.chrome); rail.rotation.z = Math.PI / 2; rail.position.set(x, Y, 0); scene.add(rail);
      const ball = new THREE.Mesh(new THREE.SphereGeometry(0.075, 32, 24), new THREE.MeshPhysicalMaterial({ color: c, emissive: c, emissiveIntensity: 1.4, roughness: 0.2, clearcoat: 1 })); ball.castShadow = true; scene.add(ball); balls.push(ball);
      const ms = [];
      for (let k = 0; k < 4; k++) { const m = new THREE.Mesh(new RoundedBox(0.06, 0.16, 0.06), new THREE.MeshStandardMaterial({ color: 0x15151a, emissive: c, emissiveIntensity: 0.0, roughness: 0.4, metalness: 0.6 })); m.position.set(x - RAIL / 2 + k * RAIL / 4 + 0.0, Y, 0); scene.add(m); ms.push(m); }
      marks.push(ms);
    });
    const bridge = new THREE.Mesh(new THREE.CylinderGeometry(0.012, 0.012, 1, 12), M.glow(0xffffff, 0)); bridge.rotation.z = Math.PI / 2; scene.add(bridge);
    const rings = []; for (let i = 0; i < 3; i++) { const r = new THREE.Mesh(new THREE.TorusGeometry(0.2, 0.01, 10, 64), M.glow(0xffffff, 0)); r.rotation.x = Math.PI / 2; scene.add(r); rings.push(r); }
    const wA = makeWave(60, CYAN, 2.2, 0.05), wB = makeWave(60, ORANGE, 2.2, 0.05);
    wA.mesh.position.set(-1.45, 0.0, 1.0); wB.mesh.position.set(1.45, 0.0, 1.0); scene.add(wA.mesh, wB.mesh);
    const dustFn = dust(scene, 120, 6, [7, 3, 5]);
    // Simulated phases (in beats), platter angles (turns) and the pitch of B.
    const N = 2880, dt = 12 / N; const pa = new Float32Array(N + 1), pb = new Float32Array(N + 1), ra = new Float32Array(N + 1), rb = new Float32Array(N + 1), pitch = new Float32Array(N + 1), lock = new Float32Array(N + 1);
    let a = 0, b = 0.35, tA = 0, tB = 0;
    for (let i = 0; i <= N; i++) {
      const t = i * dt;
      const ratio = 1 + 0.05 * (1 - easeInOut((t - 2.6) / 3)); // 126/120 -> 1
      let rateB = 2.0 * ratio;
      if (t > 6.0 && t < 7.0) { let d = ((b - a) % 4 + 4) % 4; if (d > 2) d -= 4; rateB -= d * 5.0 * easeInOut((t - 6) / 0.4) * (1 - easeInOut((t - 6.6) / 0.4)); }
      a += 2.0 * dt; b += rateB * dt; tA += 0.555 * dt; tB += 0.555 * ratio * dt;
      pa[i] = a; pb[i] = b; ra[i] = tA; rb[i] = tB; pitch[i] = ratio - 1; lock[i] = easeInOut((t - 6.6) / 0.6);
    }
    return { frame(t) {
      const i = Math.min(N, Math.floor(t / dt));
      A.spin(-TAU * ra[i]); B.spin(-TAU * rb[i]);
      armAt(A, 0.3); armAt(B, 0.3);
      A.sliderCap.position.z = 0; B.sliderCap.position.z = -pitch[i] * 0.4 * 8 * 0.5 - 0.0 + (pitch[i] === 0 ? 0 : 0);
      const ph = [pa[i], pb[i]];
      [balls[0], balls[1]].forEach((ball, d) => {
        const x0 = d === 0 ? -1.45 : 1.45; const u = ((ph[d] % 4) + 4) % 4 / 4;
        ball.position.set(x0 - RAIL / 2 + u * RAIL, Y + 0.0, 0);
        for (let k = 0; k < 4; k++) { const f = Math.exp(-Math.abs((((ph[d] % 4) + 4) % 4) - k) * 9) + Math.exp(-Math.abs((((ph[d] % 4) + 4) % 4) - k - 4) * 9); setGlow(marks[d][k], f * 4); marks[d][k].scale.y = 1 + f * 0.5; }
        setGlow(ball, 1.2 + (Math.exp(-((ph[d] % 1) * 6))) * 2.5);
      });
      // The bridge of light between the two balls: faint while they differ, solid once locked.
      const L = lock[i];
      const bx = (balls[0].position.x + balls[1].position.x) / 2, len = Math.abs(balls[1].position.x - balls[0].position.x);
      bridge.position.set(bx, Y + 0.0, 0); bridge.scale.set(1, len, 1); setGlow(bridge, 0.1 + L * 2.2 + (L > 0.9 ? Math.exp(-((ph[0] % 1) * 6)) * 2 : 0));
      bridge.position.y = Y + 0.3 * (1 - L);
      // Shock rings on every beat once locked.
      rings.forEach((r, k) => { const age = (((ph[0] % 1) + k * 0.33) % 1); r.position.set(0, 0.04, 0); r.scale.setScalar(0.4 + age * 6); setGlow(r, L * (1 - age) * 1.5); r.visible = L > 0.05; });
      bridge.visible = L > 0.05;
      for (let k = 0; k < 60; k++) { const aA = audio(ph[0], (k - 30) * 0.06), aB = audio(ph[1], (k - 30) * 0.06); const dim = 1 - Math.abs(k - 30) / 40; wA.set(k, 0.03 + aA.amp * 0.3 * dim, aA.hi); wB.set(k, 0.03 + aB.amp * 0.3 * dim, aB.hi); }
      wA.done(); wB.done();
      lights.rimA.intensity = 5 + audio(ph[0], 0).lo * 4; lights.rimB.intensity = 5 + audio(ph[1], 0).lo * 4;
      const push = easeInOut(t / 12);
      camera.position.set(0.5 * Math.sin(t / 12 * TAU) , 2.5 - 0.2 * push, 5.6 - 0.6 * push); camera.lookAt(0, 0.45, 0);
      dustFn(t);
    } };
  },
};

function RoundedBox(w, h, d) { return new THREE.BoxGeometry(w, h, d); }

// ═══ Detect: a scan finds the beat, a grid snaps onto it, a metronome keeps it, 10 s ═══
SCENES.detect = {
  duration: 10, fps: 30, bloom: 0.65,
  setup({ scene, camera, lights }) {
    camera.fov = 30; camera.updateProjectionMatrix();
    const N = 168, WIDTH = 7.2;
    const wave = makeWave(N, CYAN, WIDTH, 0.18); wave.mesh.position.set(0, 0.0, 0); scene.add(wave.mesh);
    const beatsPerBar = 4, BEATS = 28; // the ribbon holds 28 beats at 6 bars per ... 
    const amps = []; for (let i = 0; i < N; i++) amps.push(audio(0, (i / N) * BEATS));
    const peakIdx = []; for (let b = 0; b < BEATS; b++) peakIdx.push(Math.round((b / BEATS) * N));
    // The scan plane.
    const scan = new THREE.Mesh(new THREE.BoxGeometry(0.02, 1.7, 0.5), M.glow(0xffffff, 2.4)); scene.add(scan);
    const scanGlow = new THREE.Mesh(new THREE.BoxGeometry(0.5, 1.7, 0.5), new THREE.MeshBasicMaterial({ color: CYAN, transparent: true, opacity: 0.08, blending: THREE.AdditiveBlending, depthWrite: false })); scene.add(scanGlow);
    // Peak markers: spheres that pop up where the scan finds a kick.
    const pops = []; for (let b = 0; b < BEATS; b++) { const s = new THREE.Mesh(new THREE.SphereGeometry(0.07, 20, 14), new THREE.MeshPhysicalMaterial({ color: 0xffffff, emissive: AMBER, emissiveIntensity: 1.3, roughness: 0.2 })); s.visible = false; scene.add(s); pops.push(s); }
    // The grid: thin planes dropping from above.
    const grid = []; for (let b = 0; b < BEATS; b++) { const g = new THREE.Mesh(new THREE.BoxGeometry(b % 4 === 0 ? 0.03 : 0.014, 1.5, 0.3), M.glow(b % 4 === 0 ? 0xffffff : AMBER, 1.5)); g.visible = false; scene.add(g); grid.push(g); }
    // The spacing arc between two neighbouring peaks.
    const arc = new THREE.Mesh(new THREE.TorusGeometry(0.5, 0.012, 10, 64, Math.PI), M.glow(GREEN, 2)); scene.add(arc);
    // A pendulum metronome.
    const met = new THREE.Group();
    const bodyM = new THREE.Mesh(new THREE.CylinderGeometry(0.1, 0.36, 1.2, 4, 1), M.black); bodyM.rotation.y = Math.PI / 4; bodyM.scale.z = 0.62; bodyM.position.y = 0.6; bodyM.castShadow = true; met.add(bodyM);
    const baseM = new THREE.Mesh(new RoundedBoxGeometry2(0.9, 0.08, 0.56), M.anodized); baseM.position.y = 0.04; met.add(baseM);
    const pivot = new THREE.Group(); pivot.position.set(0, 0.16, 0.2); met.add(pivot);
    const rod = new THREE.Mesh(new THREE.CylinderGeometry(0.012, 0.012, 1.05, 12), M.chrome); rod.position.y = 0.5; pivot.add(rod);
    const weight = new THREE.Mesh(new THREE.BoxGeometry(0.12, 0.1, 0.08), M.gold); weight.position.y = 0.72; pivot.add(weight);
    met.position.set(-4.2, 0, 0.1); met.scale.setScalar(1.15); scene.add(met);
    const dustFn = dust(scene, 140, 8, [9, 3.5, 5]);
    const BPM_BEAT = 1.0; // one beat per second of animation... 0.5 s is too quick to follow
    return { frame(t) {
      const sc = easeInOut((t - 0.6) / 4.2); // scan position 0..1
      for (let i = 0; i < N; i++) {
        const x = i / N;
        const seen = x < sc;
        const a = amps[i];
        const pulse = seen ? 1 : 0.18;
        wave.set(i, (0.05 + a.amp * 1.2) * (0.25 + 0.75 * pulse), seen ? a.hi + a.lo * 0.3 : 0.05);
      }
      wave.done();
      const sx = -WIDTH / 2 + sc * WIDTH;
      scan.position.set(sx, 0.85, 0); scanGlow.position.set(sx - 0.25, 0.85, 0); scan.visible = scanGlow.visible = (t > 0.5 && t < 5.2);
      pops.forEach((p, b) => { const xx = peakIdx[b] / N; const vis = xx < sc && t < 7.2; p.visible = vis; if (vis) { const age = clamp01((sc - xx) * 8); p.position.set(-WIDTH / 2 + xx * WIDTH, 1.55 + 0.25 * easeOut(age), 0); p.scale.setScalar(0.3 + 0.5 * easeOut(age)); } });
      // The grid drops in beat by beat.
      grid.forEach((g, b) => { const t0 = 5.0 + b * 0.065; const k = clamp01((t - t0) / 0.5); g.visible = k > 0; const xx = -WIDTH / 2 + (peakIdx[b] / N) * WIDTH; g.position.set(xx, 0.8 + (1 - easeOut(k)) * 2.2, 0); setGlow(g, 1.4 + Math.max(0, Math.exp(-(((t * 2 - b * 0.0) % 1) * 5))) * 1.2 * (t > 7.2 ? 1 : 0) * ((Math.floor(t * 2) % BEATS === b) ? 3 : 0)); });
      const showArc = clamp01((t - 5.6) / 0.6) * (1 - clamp01((t - 8.2) / 0.6));
      arc.visible = showArc > 0.01; arc.scale.setScalar(showArc); arc.position.set(-WIDTH / 2 + (peakIdx[2] + peakIdx[3]) / 2 / N * WIDTH, 1.65, 0); arc.scale.x = ((peakIdx[3] - peakIdx[2]) / N * WIDTH) / 1.0 * showArc;
      // The metronome swings once a beat in the last third and sets the pulse of the whole ribbon.
      const sw = Math.sin(t * Math.PI * 2 * 1.0) * 0.5;
      const engaged = easeInOut((t - 6.4) / 1.2);
      pivot.rotation.z = sw * 0.6 * engaged;
      weight.position.y = 0.72 - 0.2 * Math.sin(t * 0.5) * 0;
      const beatPhase = (t * 2) % 1;
      if (t > 7.4) wave.mesh.scale.y = 1 + 0.12 * Math.exp(-beatPhase * 6); else wave.mesh.scale.y = 1;
      lights.rimA.intensity = 5 + (t > 7.4 ? Math.exp(-beatPhase * 6) * 5 : 0);
      camera.position.set(0.8 * Math.sin(t / 10 * TAU * 0.5), 2.2, 8.8); camera.lookAt(-0.6, 0.8, 0);
      dustFn(t);
    } };
  },
};

import { RoundedBoxGeometry as RoundedBoxGeometry2 } from 'three/addons/geometries/RoundedBoxGeometry.js';


// ═══ Mixer: EQ kills a band, the colour filter sweeps, the crossfader moves, 12 s ═══
SCENES.mixer = {
  duration: 12, fps: 30, bloom: 0.62,
  setup({ scene, camera, lights }) {
    camera.fov = 36; camera.updateProjectionMatrix();
    const X = makeMixer(); X.group.scale.setScalar(1.5); scene.add(X.group);
    // The spectrum: three bands of bars floating over the mixer, in the colours of the three EQ rings.
    const bands = [ { c: 0x4fb0ff, n: 20, z: -0.7 }, { c: 0x6fd66f, n: 20, z: 0 }, { c: 0xf7b73c, n: 20, z: 0.7 } ];
    bands.forEach((b) => { b.w = makeWave(b.n, b.c, 2.6, 0.18); b.w.mesh.position.set(0, 1.55, b.z * 0.0 - 0.9 + (b.z + 0.7) * 0.0); b.w.mesh.position.z = -1.8 - b.z * 0.0 + (b.z + 0.7) * 0.5; b.w.mesh.position.y = 0.55 + (b.z + 0.7) * 0.45; scene.add(b.w.mesh); });
    // Light cones from the two decks, and the filter's sheet.
    const coneA = new THREE.Mesh(new THREE.ConeGeometry(0.26, 1.7, 32, 1, true), new THREE.MeshBasicMaterial({ color: CYAN, transparent: true, opacity: 0.1, blending: THREE.AdditiveBlending, depthWrite: false, side: THREE.DoubleSide })); coneA.position.set(-1.7, 1.2, 0.5); coneA.rotation.z = 0.7; scene.add(coneA);
    const coneB = new THREE.Mesh(new THREE.ConeGeometry(0.26, 1.7, 32, 1, true), new THREE.MeshBasicMaterial({ color: ORANGE, transparent: true, opacity: 0.1, blending: THREE.AdditiveBlending, depthWrite: false, side: THREE.DoubleSide })); coneB.position.set(1.7, 1.2, 0.5); coneB.rotation.z = -0.7; scene.add(coneB);
    const sheet = new THREE.Mesh(new THREE.PlaneGeometry(0.05, 1.9), new THREE.MeshBasicMaterial({ color: C_PINK, transparent: true, opacity: 0.35, blending: THREE.AdditiveBlending, side: THREE.DoubleSide, depthWrite: false })); sheet.position.set(0, 1.6, -1.2); scene.add(sheet);
    const dustFn = dust(scene, 140, 2, [7, 3.5, 5]);
    // Knob indices: channel A is 0-4 (TRIM, HI, MID, LOW, COLOR), channel B is 5-9, master 10-11.
    const ang = (k, v) => { X.knobs[k].knob.rotation.y = (v - 0.5) * 2 * 2.35; };
    return { frame(t) {
      const hi = 0.5 + 0.5 * easeInOut((t - 0.8) / 1.2) * (1 - easeInOut((t - 2.6) / 0.9));        // HI up, then back
      const low = 1 - 0.5 * easeInOut((t - 3.0) / 1.0) - 0.5 * 0.9 * 0 ;                          // LOW to the kill
      const lowV = 0.5 - 0.5 * easeInOut((t - 3.2) / 1.0) * (1 - easeInOut((t - 5.2) / 1.0));
      const midV = 0.5 - 0.35 * easeInOut((t - 5.8) / 0.8) * (1 - easeInOut((t - 7.0) / 0.8));
      const colorV = t < 7.8 ? 0.5 : (t < 9.2 ? 0.5 - 0.42 * easeInOut((t - 7.8) / 0.7) : 0.08 + 0.92 * easeInOut((t - 9.2) / 1.4) * 0 + 0.0);
      const colorV2 = t < 7.8 ? 0.5 : t < 8.6 ? lerp(0.5, 0.08, easeInOut((t - 7.8) / 0.8)) : t < 10.0 ? lerp(0.08, 0.95, easeInOut((t - 8.6) / 1.4)) : lerp(0.95, 0.5, easeInOut((t - 10.0) / 1.2));
      ang(1, hi); ang(3, lowV); ang(2, midV); ang(4, colorV2); ang(0, 0.5); ang(5 + 1, 0.5 + 0.1 * Math.sin(t)); ang(10, 0.7); ang(11, 0.5);
      setGlow(X.knobs[1].ring, 4 + 4 * (hi - 0.5) * 2); setGlow(X.knobs[3].ring, 3 + 5 * (1 - lowV * 2 > 0 ? 1 : 0.2));
      const cross = t < 8.8 ? 0.0 : 0.0;
      const xf = clamp01((t - 8.6) / 2.6) ; const xfPos = 0.5 + 0.5 * Math.sin(Math.min(1, xf) * Math.PI - Math.PI / 2) * 1.0;
      const cf = X.faders.find((f) => f.horizontal); cf.cap.position.x = lerp(-0.3, 0.3, t < 8.6 ? 0.5 : xfPos);
      X.faders.filter((f) => !f.horizontal).forEach((f, i) => { f.cap.position.z = f.z + (i === 0 ? 0 : 0) + Math.sin(t * 0.7 + i) * 0.02; });
      const beat = t * 2;
      bands.forEach((b, bi) => {
        const gain = bi === 2 ? lerp(1, 1.6, (hi - 0.5) * 2) * 1 : bi === 0 ? Math.max(0.0, 1 - Math.max(0, 0.5 - lowV) * 2.2 / 0.5 * 0.5 * 1) : lerp(1, 0.4, (0.5 - midV) / 0.35 * (bi === 1 ? 1 : 0) + 0);
        const lowGain = bi === 0 ? clamp01((lowV) / 0.45) : 1;
        const midGain = bi === 1 ? lerp(0.25, 1, clamp01((midV - 0.15) / 0.35)) : 1;
        const hiGain = bi === 2 ? lerp(0.8, 1.8, clamp01(hi * 2 - 0.8)) : 1;
        const cutLP = colorV2 < 0.47 ? colorV2 / 0.47 : 1;             // LP: the high bands go
        const cutHP = colorV2 > 0.53 ? 1 - (colorV2 - 0.53) / 0.47 : 1; // HP: the low bands go
        const colorGain = bi === 2 ? cutLP : bi === 0 ? cutHP : lerp(1, 0.55, 1 - Math.min(cutLP, cutHP));
        for (let i = 0; i < b.n; i++) {
          const a = audio(beat, (i - 10) * 0.11); const src = bi === 0 ? a.lo : bi === 1 ? a.amp * 0.8 : a.hi + 0.1;
          b.w.set(i, 0.02 + src * 0.7 * lowGain * midGain * hiGain * colorGain, 0.2 + 0.3 * src);
        }
        b.w.done();
      });
      sheet.visible = t > 7.6 && t < 11.4; sheet.position.x = lerp(-1.3, 1.3, clamp01((colorV2 - 0.0) / 1.0)); sheet.material.opacity = 0.35;
      const lvA = audio(beat, 0).amp * (1 - xfPos * (t > 8.6 ? 1 : 0)), lvB = audio(beat + 0.5, 0).amp * (t > 8.6 ? xfPos : 0.2);
      X.setMeter(0, lvA * 0.95); X.setMeter(1, lvB * 0.95);
      coneA.material.opacity = 0.02 + 0.1 * (t > 8.6 ? 1 - xfPos : 1); coneB.material.opacity = 0.02 + 0.1 * (t > 8.6 ? xfPos : 0.3);
      lights.rimA.intensity = 4 + 6 * (t > 8.6 ? 1 - xfPos : 1); lights.rimB.intensity = 4 + 6 * (t > 8.6 ? xfPos : 0.3);
      const push = 0.5 + 0.5 * Math.sin(t / 12 * TAU - Math.PI / 2);
      camera.position.set(1.2 * Math.sin(t / 12 * TAU), 3.6 - 0.5 * push, 5.8 - 0.5 * push); camera.lookAt(0, 0.75, -0.55);
      dustFn(t);
    } };
  },
};
const C_PINK = 0xf2487f;

// ═══ Signal: the sound's path from the records to the speaker, 10 s ═══
SCENES.signal = {
  duration: 10, fps: 30, bloom: 0.7,
  setup({ scene, camera, lights }) {
    camera.fov = 30; camera.updateProjectionMatrix();
    const block = (w, h, d, x, y, z, glowC) => {
      const g = new THREE.Group();
      const b = new THREE.Mesh(new RoundedBoxGeometry(w, h, d, 5, 0.04), M.black); b.castShadow = b.receiveShadow = true; g.add(b);
      const l = new THREE.Mesh(new THREE.BoxGeometry(w * 0.8, 0.012, 0.012), M.glow(glowC, 2)); l.position.set(0, h / 2 + 0.002, d / 2 - 0.03); g.add(l);
      g.position.set(x, y, z); scene.add(g); return { g, l, b };
    };
    // Path (left to right): two decks, two channel strips (EQ), the crossfader, the effects, the limiter, the speaker.
    const dA = block(0.8, 0.14, 0.7, -4.6, 0.07, -0.9, CYAN), dB = block(0.8, 0.14, 0.7, -4.6, 0.07, 0.9, ORANGE);
    for (const [d, c] of [[dA, CYAN], [dB, ORANGE]]) { const disc = new THREE.Mesh(new THREE.CylinderGeometry(0.28, 0.28, 0.03, 48), M.alu); disc.position.y = 0.16; d.g.add(disc); const lab = new THREE.Mesh(new THREE.CylinderGeometry(0.09, 0.09, 0.034, 32), M.glow(c, 1.5)); lab.position.y = 0.162; d.g.add(lab); d.disc = disc; }
    const eqA = block(0.7, 0.3, 0.62, -3.0, 0.15, -0.9, CYAN), eqB = block(0.7, 0.3, 0.62, -3.0, 0.15, 0.9, ORANGE);
    const knobsEq = []; for (const e of [eqA, eqB]) for (let k = 0; k < 3; k++) { const kn = new THREE.Mesh(new THREE.CylinderGeometry(0.06, 0.07, 0.06, 32), M.alu); kn.position.set(-0.2 + k * 0.2, 0.18, 0); e.g.add(kn); knobsEq.push(kn); }
    const fadA = block(0.5, 0.1, 0.62, -1.8, 0.05, -0.9, CYAN), fadB = block(0.5, 0.1, 0.62, -1.8, 0.05, 0.9, ORANGE);
    const capA = new THREE.Mesh(new RoundedBoxGeometry(0.1, 0.05, 0.14, 2, 0.01), M.chrome); capA.position.set(0, 0.08, 0); fadA.g.add(capA);
    const capB = new THREE.Mesh(new RoundedBoxGeometry(0.1, 0.05, 0.14, 2, 0.01), M.chrome); capB.position.set(0, 0.08, 0); fadB.g.add(capB);
    const xf = block(0.9, 0.12, 0.5, -0.5, 0.06, 0, 0xffffff);
    const xfCap = new THREE.Mesh(new RoundedBoxGeometry(0.12, 0.05, 0.12, 2, 0.01), M.chrome); xfCap.position.set(0, 0.1, 0); xf.g.add(xfCap);
    const fx = block(0.8, 0.5, 0.8, 1.1, 0.25, 0, AMBER);
    const swirl = new THREE.Mesh(new THREE.TorusKnotGeometry(0.18, 0.045, 96, 12, 2, 3), M.glow(AMBER, 1.6)); swirl.position.y = 0.55; fx.g.add(swirl);
    const lim = block(0.7, 0.3, 0.7, 2.6, 0.15, 0, 0xf0384a);
    const clipBars = new THREE.Mesh(new THREE.BoxGeometry(0.4, 0.02, 0.05), M.glow(0xf0384a, 2.4)); clipBars.position.set(0, 0.17, 0); lim.g.add(clipBars);
    // The speaker: a cabinet with a cone that pumps.
    const sp = new THREE.Group(); const cab = new THREE.Mesh(new RoundedBoxGeometry(1.0, 1.5, 0.7, 6, 0.05), M.black); cab.position.y = 0.75; cab.castShadow = true; sp.add(cab);
    const surround = new THREE.Mesh(new THREE.TorusGeometry(0.34, 0.035, 14, 64), M.rubber); surround.position.set(0, 0.55, 0.36); sp.add(surround);
    const cone = new THREE.Mesh(new THREE.ConeGeometry(0.33, 0.22, 64, 1, true), new THREE.MeshPhysicalMaterial({ color: 0x1b1b20, metalness: 0.4, roughness: 0.5, side: THREE.DoubleSide })); cone.rotation.x = -Math.PI / 2; cone.position.set(0, 0.55, 0.3); sp.add(cone);
    const dust2 = new THREE.Mesh(new THREE.SphereGeometry(0.08, 24, 16, 0, TAU, 0, Math.PI / 2), M.alu); dust2.rotation.x = Math.PI / 2; dust2.position.set(0, 0.55, 0.36); sp.add(dust2);
    const tweeter = new THREE.Mesh(new THREE.TorusGeometry(0.11, 0.02, 12, 40), M.alu); tweeter.position.set(0, 1.18, 0.36); sp.add(tweeter);
    sp.position.set(4.3, 0, 0); scene.add(sp);
    const waves = []; for (let i = 0; i < 4; i++) { const w = new THREE.Mesh(new THREE.TorusGeometry(0.3, 0.012, 10, 64), M.glow(0xffffff, 0)); w.position.set(4.3, 0.55, 0.4); scene.add(w); waves.push(w); }
    // Tubes of light between the blocks, and the particles that flow through them.
    const paths = [
      [V(-4.2, 0.2, -0.9), V(-3.4, 0.2, -0.9)], [V(-2.6, 0.2, -0.9), V(-2.1, 0.15, -0.9)], [V(-1.5, 0.12, -0.9), V(-0.9, 0.12, -0.3), V(-0.9, 0.12, -0.0)],
      [V(-4.2, 0.2, 0.9), V(-3.4, 0.2, 0.9)], [V(-2.6, 0.2, 0.9), V(-2.1, 0.15, 0.9)], [V(-1.5, 0.12, 0.9), V(-0.9, 0.12, 0.3), V(-0.9, 0.12, 0.0)],
      [V(-0.1, 0.12, 0.0), V(0.7, 0.3, 0)], [V(1.5, 0.3, 0), V(2.2, 0.25, 0)], [V(3.0, 0.25, 0), V(3.7, 0.55, 0)],
    ];
    const curves = paths.map((p) => p.length === 2 ? new THREE.LineCurve3(p[0], p[1]) : new THREE.CatmullRomCurve3(p));
    curves.forEach((c, i) => { const tube = new THREE.Mesh(new THREE.TubeGeometry(c, 24, 0.012, 8), new THREE.MeshPhysicalMaterial({ color: 0xdde8ff, transparent: true, opacity: 0.35, roughness: 0.1, transmission: 0.0, metalness: 0.2, emissive: 0x223355, emissiveIntensity: 0.6 })); scene.add(tube); });
    const PC = 22; const orbs = []; const colors = [CYAN, CYAN, CYAN, ORANGE, ORANGE, ORANGE, 0xffffff, 0xffffff, 0xffffff];
    curves.forEach((c, ci) => { for (let k = 0; k < PC; k++) { const o = new THREE.Mesh(new THREE.SphereGeometry(0.03, 14, 10), new THREE.MeshBasicMaterial({ color: colors[ci] })); scene.add(o); orbs.push({ o, c, k, ci }); } });
    const dustFn = dust(scene, 120, 12, [11, 3.5, 5]);
    return { frame(t) {
      const beat = t * 2; // 120 BPM
      const kick = Math.exp(-((beat % 1) * 7));
      dA.disc.rotation.y = -t * 3.5; dB.disc.rotation.y = -t * 3.5 * 1.04;
      knobsEq.forEach((k, i) => { k.rotation.y = Math.sin(t * 0.9 + i) * 1.5; });
      capA.position.x = Math.sin(t * 0.7) * 0.14; capB.position.x = Math.sin(t * 0.7 + 2) * 0.14;
      xfCap.position.x = Math.sin(t / 10 * TAU) * 0.3;
      swirl.rotation.y = t * 1.4; swirl.rotation.x = t * 0.7;
      clipBars.scale.x = 0.6 + 0.4 * (0.5 + 0.5 * Math.sin(t * 6));
      cone.scale.z = 1 + kick * 0.5; cone.position.z = 0.3 + kick * 0.05; dust2.position.z = 0.36 + kick * 0.05; surround.scale.setScalar(1 + kick * 0.02);
      waves.forEach((w, k) => { const age = ((beat + k * 0.25) % 1); w.position.z = 0.4 + age * 3; w.scale.setScalar(1 + age * 2.4); setGlow(w, (1 - age) * 1.6); });
      // Particles: each flows along its tube; the line after the crossfader carries the mix (white).
      orbs.forEach((p) => { const u = ((p.k / PC) + t * (p.ci < 6 ? 0.22 : 0.3)) % 1; const pt = p.c.getPointAt(u); p.o.position.copy(pt); p.o.scale.setScalar(0.7 + 0.8 * kick * (p.ci > 5 ? 1 : 0.4)); });
      lights.rimA.intensity = 5 + kick * 4; lights.rimB.intensity = 5 + kick * 4;
      camera.position.set(Math.sin(t / 10 * TAU) * 1.8, 5.2, 12.8); camera.lookAt(0, 0.4, 0);
      dustFn(t);
    } };
  },
};
