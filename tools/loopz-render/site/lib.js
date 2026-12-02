// Procedural models for the VTLoopz renderings: a direct-drive turntable (every part separate, for exploded views),
// a DJ mixer, waveform ribbons. Units: the turntable chassis is 1.6 wide, 1.2 deep.
import * as THREE from 'three';
import { RoundedBoxGeometry } from 'three/addons/geometries/RoundedBoxGeometry.js';
import { LineSegments2 } from 'three/addons/lines/LineSegments2.js';
import { LineSegmentsGeometry } from 'three/addons/lines/LineSegmentsGeometry.js';
import { LineMaterial } from 'three/addons/lines/LineMaterial.js';

export const STYLE = { bp: false };
export const CYAN = 0x27b7f0, ORANGE = 0xff7b3a, GREEN = 0x3ddc84, AMBER = 0xf7b73c;

export function rng(seed) { let s = seed >>> 0; return () => { s = (s * 1664525 + 1013904223) >>> 0; return s / 4294967296; }; }
export const ease = (t) => { t = Math.min(1, Math.max(0, t)); return t * t * (3 - 2 * t); };
export const easeOut = (t) => { t = Math.min(1, Math.max(0, t)); return 1 - Math.pow(1 - t, 3); };
export const easeInOut = (t) => { t = Math.min(1, Math.max(0, t)); return t < 0.5 ? 4 * t * t * t : 1 - Math.pow(-2 * t + 2, 3) / 2; };
export const lerp = (a, b, t) => a + (b - a) * t;
export const clamp01 = (t) => Math.min(1, Math.max(0, t));

export const M = {
  black: new THREE.MeshPhysicalMaterial({ color: 0x0c0c0e, metalness: 0.85, roughness: 0.38, clearcoat: 0.3, clearcoatRoughness: 0.4 }),
  anodized: new THREE.MeshPhysicalMaterial({ color: 0x1b1c20, metalness: 0.9, roughness: 0.3 }),
  alu: new THREE.MeshPhysicalMaterial({ color: 0xc4c8d0, metalness: 1, roughness: 0.22 }),
  steel: new THREE.MeshPhysicalMaterial({ color: 0x8e939c, metalness: 1, roughness: 0.3 }),
  chrome: new THREE.MeshPhysicalMaterial({ color: 0xf0f2f6, metalness: 1, roughness: 0.06 }),
  rubber: new THREE.MeshStandardMaterial({ color: 0x050506, metalness: 0, roughness: 0.9 }),
  felt: new THREE.MeshStandardMaterial({ color: 0x1b1b20, metalness: 0, roughness: 1 }),
  copper: new THREE.MeshPhysicalMaterial({ color: 0xc07a3c, metalness: 1, roughness: 0.28 }),
  gold: new THREE.MeshPhysicalMaterial({ color: 0xe6b84a, metalness: 1, roughness: 0.22 }),
  pcb: new THREE.MeshPhysicalMaterial({ color: 0x0a5a3a, metalness: 0.2, roughness: 0.55, clearcoat: 0.6 }),
  chip: new THREE.MeshStandardMaterial({ color: 0x101012, metalness: 0.3, roughness: 0.5 }),
  glass: new THREE.MeshPhysicalMaterial({ color: 0xcfe6ff, metalness: 0, roughness: 0.05, transmission: 1, thickness: 0.05, ior: 1.45, transparent: true, opacity: 0.35, clearcoat: 1 }),
  glow: (c, k = 3) => { const m = new THREE.MeshStandardMaterial({ color: 0x000000, emissive: c, emissiveIntensity: k, roughness: 0.5 }); m.userData.glow = c; return m; },
};

// ─── Textures ───
let coinImage = null;
export async function loadAssets() {
  coinImage = await new Promise((res) => { const i = new Image(); i.onload = () => res(i); i.onerror = () => res(null); i.src = 'coin.png'; });
}

export function recordTextures(color) {
  const S = 2048;
  const c = document.createElement('canvas'); c.width = c.height = S;
  const g = c.getContext('2d');
  g.fillStyle = '#050507'; g.fillRect(0, 0, S, S);
  const cx = S / 2, R = S / 2;
  const r = rng(11);
  // Grooves: thousands of fine rings, with brighter track gaps.
  for (let rr = R * 0.97; rr > R * 0.36; rr -= 1.6) {
    const gap = Math.floor((rr / R) * 40) % 9 === 0;
    g.strokeStyle = gap ? 'rgba(20,20,26,1)' : `rgba(${60 + r() * 40},${60 + r() * 40},${70 + r() * 40},0.55)`;
    g.lineWidth = gap ? 2.4 : 0.8; g.beginPath(); g.arc(cx, cx, rr, 0, Math.PI * 2); g.stroke();
  }
  // Label.
  const lr = R * 0.34;
  const grad = g.createRadialGradient(cx, cx, 0, cx, cx, lr);
  const col = '#' + color.toString(16).padStart(6, '0');
  grad.addColorStop(0, '#ffffff'); grad.addColorStop(0.18, col); grad.addColorStop(1, '#0a0a0c');
  g.fillStyle = grad; g.beginPath(); g.arc(cx, cx, lr, 0, Math.PI * 2); g.fill();
  g.strokeStyle = 'rgba(255,255,255,0.8)'; g.lineWidth = 6; g.beginPath(); g.arc(cx, cx, lr * 0.97, 0, Math.PI * 2); g.stroke();
  if (coinImage) { g.save(); g.beginPath(); g.arc(cx, cx, lr * 0.62, 0, Math.PI * 2); g.clip(); g.drawImage(coinImage, cx - lr * 0.62, cx - lr * 0.62, lr * 1.24, lr * 1.24); g.restore(); }
  g.fillStyle = '#e8e8e8'; g.beginPath(); g.arc(cx, cx, 9, 0, Math.PI * 2); g.fill();
  const map = new THREE.CanvasTexture(c); map.colorSpace = THREE.SRGBColorSpace; map.anisotropy = 8;
  // Bump: the grooves only.
  const b = document.createElement('canvas'); b.width = b.height = 1024;
  const gb = b.getContext('2d'); gb.fillStyle = '#808080'; gb.fillRect(0, 0, 1024, 1024);
  for (let rr = 497; rr > 180; rr -= 1.1) { gb.strokeStyle = `rgba(${90 + (rr * 7) % 90},${90 + (rr * 7) % 90},${90 + (rr * 7) % 90},1)`; gb.lineWidth = 0.7; gb.beginPath(); gb.arc(512, 512, rr, 0, Math.PI * 2); gb.stroke(); }
  const bump = new THREE.CanvasTexture(b);
  return { map, bump };
}

// ─── The turntable ───
export function makeTurntable(opts = {}) {
  const deckColor = opts.color ?? CYAN;
  const T = { group: new THREE.Group(), parts: {} };
  const P = T.parts;
  const add = (name, obj) => { P[name] = obj; T.group.add(obj); return obj; };

  // Chassis: a heavy rounded block with a brushed top plate and a recess for the platter.
  const chassis = new THREE.Group();
  const body = new THREE.Mesh(new RoundedBoxGeometry(1.64, 0.16, 1.22, 6, 0.035), M.black); body.castShadow = body.receiveShadow = true; body.position.y = 0.08; chassis.add(body);
  const plate = new THREE.Mesh(new RoundedBoxGeometry(1.58, 0.02, 1.16, 4, 0.01), M.anodized); plate.position.y = 0.168; plate.receiveShadow = true; chassis.add(plate);
  // Start/stop button, speed buttons, strobe lamp.
  const ss = new THREE.Mesh(new RoundedBoxGeometry(0.17, 0.03, 0.15, 3, 0.01), M.alu); ss.position.set(-0.66, 0.19, 0.5); chassis.add(ss);
  for (let i = 0; i < 2; i++) { const b = new THREE.Mesh(new RoundedBoxGeometry(0.075, 0.022, 0.05, 2, 0.008), M.chrome); b.position.set(-0.44 + i * 0.1, 0.188, 0.52); chassis.add(b);
    const l = new THREE.Mesh(new THREE.BoxGeometry(0.03, 0.006, 0.012), M.glow(GREEN, 4)); l.position.set(-0.44 + i * 0.1, 0.2, 0.52); chassis.add(l); }
  const lamp = new THREE.Mesh(new THREE.SphereGeometry(0.025, 16, 12), M.glow(0xffb040, 5)); lamp.position.set(0.37, 0.18, 0.52); chassis.add(lamp);
  // Target-light arm and knob at the corners.
  const knob = new THREE.Mesh(new THREE.CylinderGeometry(0.055, 0.055, 0.05, 32), M.alu); knob.position.set(-0.7, 0.195, -0.5); chassis.add(knob);
  add('chassis', chassis);

  // Feet.
  P.feet = [];
  for (const [x, z] of [[-0.72, -0.5], [0.72, -0.5], [-0.72, 0.5], [0.72, 0.5]]) {
    const f = new THREE.Group();
    const cyl = new THREE.Mesh(new THREE.CylinderGeometry(0.06, 0.07, 0.07, 32), M.rubber); cyl.position.y = -0.035;
    const ring = new THREE.Mesh(new THREE.TorusGeometry(0.058, 0.008, 12, 32), M.alu); ring.rotation.x = Math.PI / 2; ring.position.y = -0.002;
    f.add(cyl, ring); f.position.set(x, 0, z); T.group.add(f); P.feet.push(f);
  }

  // Motor: stator with copper coils, a rotor magnet ring, the shaft.
  const motor = new THREE.Group();
  const stator = new THREE.Mesh(new THREE.CylinderGeometry(0.17, 0.17, 0.05, 48), M.steel); motor.add(stator);
  for (let i = 0; i < 12; i++) {
    const a = (i / 12) * Math.PI * 2;
    const coil = new THREE.Mesh(new THREE.CylinderGeometry(0.026, 0.026, 0.07, 20), M.copper);
    coil.position.set(Math.cos(a) * 0.12, 0.045, Math.sin(a) * 0.12); motor.add(coil);
    const pin = new THREE.Mesh(new THREE.CylinderGeometry(0.012, 0.012, 0.09, 12), M.steel); pin.position.copy(coil.position); motor.add(pin);
  }
  const magnet = new THREE.Mesh(new THREE.TorusGeometry(0.17, 0.018, 16, 64), M.chrome); magnet.rotation.x = Math.PI / 2; magnet.position.y = 0.085; motor.add(magnet);
  motor.position.set(-0.28, 0.1, 0.02);
  add('motor', motor);

  // Control board with chips, pins and traces.
  const pcb = new THREE.Group();
  const board = new THREE.Mesh(new THREE.BoxGeometry(0.55, 0.012, 0.32), M.pcb); board.receiveShadow = true; pcb.add(board);
  const r = rng(5);
  for (let i = 0; i < 16; i++) {
    const w = 0.03 + r() * 0.06, d = 0.02 + r() * 0.05;
    const chip = new THREE.Mesh(new THREE.BoxGeometry(w, 0.012, d), i % 3 ? M.chip : M.gold);
    chip.position.set((r() - 0.5) * 0.46, 0.012, (r() - 0.5) * 0.25); chip.castShadow = true; pcb.add(chip);
  }
  const tr = new THREE.LineBasicMaterial({ color: 0xe6b84a });
  for (let i = 0; i < 18; i++) {
    const p = [new THREE.Vector3((r() - 0.5) * 0.5, 0.0072, (r() - 0.5) * 0.3)]; p.push(new THREE.Vector3(p[0].x + (r() - 0.5) * 0.2, 0.0072, p[0].z)); p.push(new THREE.Vector3(p[1].x, 0.0072, p[1].z + (r() - 0.5) * 0.15));
    pcb.add(new THREE.Line(new THREE.BufferGeometry().setFromPoints(p), tr));
  }
  pcb.position.set(0.26, 0.095, 0.28);
  add('pcb', pcb);

  // Platter: a heavy die-cast disc with the strobe dots round its rim and a spindle in the middle.
  const platter = new THREE.Group();
  const disc = new THREE.Mesh(new THREE.CylinderGeometry(0.47, 0.47, 0.06, 96), new THREE.MeshPhysicalMaterial({ color: 0x70747c, metalness: 1, roughness: 0.34 })); disc.castShadow = disc.receiveShadow = true; platter.add(disc);
  const lip = new THREE.Mesh(new THREE.TorusGeometry(0.468, 0.006, 8, 96), M.chrome); lip.rotation.x = Math.PI / 2; lip.position.y = 0.03; platter.add(lip);
  const dotGeo = new THREE.CylinderGeometry(0.0075, 0.0075, 0.004, 10);
  const dots = new THREE.InstancedMesh(dotGeo, M.rubber, 180);
  const m4 = new THREE.Matrix4();
  for (let i = 0; i < 180; i++) { const a = (i / 180) * Math.PI * 2, rr = i % 2 ? 0.447 : 0.43; m4.makeTranslation(Math.cos(a) * rr, 0.0302, Math.sin(a) * rr); dots.setMatrixAt(i, m4); }
  platter.add(dots);
  platter.position.set(-0.28, 0.2, 0.02);
  T.platterSpin = new THREE.Group(); platter.add(T.platterSpin);
  add('platter', platter);

  const mat = new THREE.Mesh(new THREE.CylinderGeometry(0.455, 0.455, 0.008, 96), M.felt); mat.position.set(-0.28, 0.2 + 0.034, 0.02); mat.receiveShadow = true;
  add('mat', mat);

  const rec = new THREE.Group();
  const tex = recordTextures(deckColor);
  const vinyl = new THREE.Mesh(new THREE.CylinderGeometry(0.44, 0.44, 0.006, 128), [
    new THREE.MeshPhysicalMaterial({ color: 0x0a0a0c, metalness: 0.2, roughness: 0.32, clearcoat: 0.9, clearcoatRoughness: 0.18, bumpMap: tex.bump, bumpScale: 0.6 }),
    new THREE.MeshPhysicalMaterial({ map: tex.map, metalness: 0.15, roughness: 0.3, clearcoat: 1, clearcoatRoughness: 0.12, bumpMap: tex.bump, bumpScale: 0.9 }),
    new THREE.MeshPhysicalMaterial({ color: 0x0a0a0c, metalness: 0.2, roughness: 0.4 }),
  ]);
  vinyl.castShadow = vinyl.receiveShadow = true; rec.add(vinyl);
  const spindle = new THREE.Mesh(new THREE.CylinderGeometry(0.0065, 0.0065, 0.05, 20), M.chrome); spindle.position.y = 0.022; rec.add(spindle);
  if (STYLE.bp) recordLines(0.44, 0.0036, rec);
  rec.position.set(-0.28, 0.2 + 0.042, 0.02);
  T.record = rec;
  add('record', rec);

  // Pitch slider: a slot with a metal cap, a scale of ticks and a green centre LED.
  const slider = new THREE.Group();
  const slot = new THREE.Mesh(new RoundedBoxGeometry(0.1, 0.02, 0.44, 3, 0.008), M.alu); slot.position.y = 0.01; slider.add(slot);
  const groove = new THREE.Mesh(new THREE.BoxGeometry(0.014, 0.004, 0.4), M.rubber); groove.position.y = 0.022; slider.add(groove);
  for (let i = -8; i <= 8; i++) { const t = new THREE.Mesh(new THREE.BoxGeometry(i % 4 ? 0.014 : 0.024, 0.003, 0.003), M.rubber); t.position.set(-0.038, 0.022, i * 0.023); slider.add(t); }
  const led = new THREE.Mesh(new THREE.BoxGeometry(0.02, 0.004, 0.008), M.glow(GREEN, 5)); led.position.set(0.034, 0.022, 0); slider.add(led);
  const cap = new THREE.Group();
  const capBody = new THREE.Mesh(new RoundedBoxGeometry(0.075, 0.035, 0.07, 3, 0.008), M.black); cap.add(capBody);
  for (let i = -2; i <= 2; i++) { const l = new THREE.Mesh(new THREE.BoxGeometry(0.07, 0.004, 0.004), M.alu); l.position.set(0, 0.019, i * 0.012); cap.add(l); }
  cap.position.y = 0.035; slider.add(cap); T.sliderCap = cap;
  slider.position.set(0.7, 0.168, 0.3);
  add('slider', slider);

  // Tonearm: a base with a gimbal ring, an S-shaped tube, a headshell with a cartridge, a counterweight.
  const arm = new THREE.Group();
  const base = new THREE.Mesh(new THREE.CylinderGeometry(0.09, 0.1, 0.07, 40), M.alu); base.position.y = 0.035; base.castShadow = true; arm.add(base);
  const ring = new THREE.Mesh(new THREE.TorusGeometry(0.075, 0.01, 14, 40), M.chrome); ring.rotation.x = Math.PI / 2; ring.position.y = 0.075; arm.add(ring);
  const pivotGroup = new THREE.Group(); pivotGroup.position.y = 0.1; arm.add(pivotGroup); T.armPivot = pivotGroup;
  const hub = new THREE.Mesh(new THREE.CylinderGeometry(0.035, 0.04, 0.05, 28), M.chrome); hub.castShadow = true; pivotGroup.add(hub);
  const curve = new THREE.CatmullRomCurve3([new THREE.Vector3(0, 0, 0), new THREE.Vector3(0.012, 0, 0.25), new THREE.Vector3(0.05, 0, 0.55), new THREE.Vector3(0.09, 0, 0.8), new THREE.Vector3(0.075, 0, 0.92)]);
  const tube = new THREE.Mesh(new THREE.TubeGeometry(curve, 48, 0.0125, 16), M.alu); tube.castShadow = true; pivotGroup.add(tube);
  const head = new THREE.Group();
  const shell = new THREE.Mesh(new RoundedBoxGeometry(0.075, 0.016, 0.12, 3, 0.006), M.black); shell.castShadow = true; head.add(shell);
  const cart = new THREE.Mesh(new RoundedBoxGeometry(0.05, 0.03, 0.05, 3, 0.006), M.anodized); cart.position.set(0, -0.022, 0.015); head.add(cart);
  const tip = new THREE.Mesh(new THREE.ConeGeometry(0.004, 0.03, 12), M.chrome); tip.position.set(0, -0.052, 0.03); tip.rotation.x = Math.PI; head.add(tip);
  const col = new THREE.Mesh(new THREE.BoxGeometry(0.075, 0.004, 0.012), M.glow(deckColor, 2)); col.position.set(0, 0.011, -0.05); head.add(col);
  head.position.set(0.075, 0.0, 0.95); head.rotation.y = -0.28; pivotGroup.add(head);
  const cw = new THREE.Mesh(new THREE.CylinderGeometry(0.052, 0.052, 0.09, 36), M.steel); cw.rotation.x = Math.PI / 2; cw.position.set(-0.004, 0, -0.17); cw.castShadow = true; pivotGroup.add(cw);
  const cwRing = new THREE.Mesh(new THREE.CylinderGeometry(0.054, 0.054, 0.012, 36), M.black); cwRing.rotation.x = Math.PI / 2; cwRing.position.set(-0.004, 0, -0.2); pivotGroup.add(cwRing);
  arm.position.set(0.6, 0.168, -0.42);
  T.armHead = head;
  add('arm', arm);

  // Arm rest.
  const rest = new THREE.Mesh(new RoundedBoxGeometry(0.04, 0.05, 0.04, 2, 0.01), M.alu); rest.position.set(0.55, 0.19, 0.5); T.group.add(rest);

  // Dust cover: a hinged glass lid.
  const cover = new THREE.Group();
  const lid = new THREE.Mesh(new RoundedBoxGeometry(1.6, 0.2, 1.18, 4, 0.02), M.glass); lid.position.set(0, 0.1, 0.0); cover.add(lid);
  for (const sx of [-0.55, 0.55]) { const h = new THREE.Mesh(new THREE.BoxGeometry(0.2, 0.05, 0.06), M.alu); h.position.set(sx, 0.05, -0.58); cover.add(h); }
  cover.position.set(0, 0.5, 0.0);
  T.cover = cover;
  add('cover', cover);
  cover.visible = opts.cover === true;

  // Rest poses (set by scenes): platter angle, arm yaw.
  T.setArm = (park, onRecord, lift) => {
    // yaw of the arm about its pivot: parked is out to the right, on the record points to the platter.
    const yaw = lerp(park, onRecord, 1);
    pivotGroup.rotation.y = yaw;
    pivotGroup.rotation.z = lift * 0.06;
  };
  T.spin = (angle) => { rec.rotation.y = angle; platter.rotation.y = angle; };
  return T;
}

// ─── Waveform ribbons ───
export function makeWave(n, color, width = 4, depth = 0.05) {
  const mesh = new THREE.InstancedMesh(new RoundedBoxGeometry(width / n * 0.78, 1, depth, 2, 0.006), new THREE.MeshPhysicalMaterial({ color: 0xffffff, metalness: 0.3, roughness: 0.25, emissive: color, emissiveIntensity: 0.16, clearcoat: 0.7 }), n);
  mesh.castShadow = true;
  const col = new THREE.Color();
  const m = new THREE.Matrix4(), q = new THREE.Quaternion(), p = new THREE.Vector3(), s = new THREE.Vector3(), base = new THREE.Color(color);
  const api = { mesh, n, width,
    set(i, h, bright = 0.5) { p.set(-width / 2 + (i + 0.5) * width / n, 0, 0); s.set(1, Math.max(h, 0.004), 1); m.compose(p, q, s); mesh.setMatrixAt(i, m);
      col.copy(base).lerp(new THREE.Color(0xffffff), clamp01(bright) * 0.45); mesh.setColorAt(i, col); },
    done() { mesh.instanceMatrix.needsUpdate = true; if (mesh.instanceColor) mesh.instanceColor.needsUpdate = true; } };
  for (let i = 0; i < n; i++) api.set(i, 0.01);
  api.done();
  return api;
}

// A deterministic stand-in for music: four on the floor with hats and a bass swell, as a function of time in beats.
export function audio(tBeats, x) { // x in beats offset
  const b = tBeats + x;
  const kick = Math.exp(-((b % 1) * 7)) * (Math.floor(b) % 1 === 0 ? 1 : 1);
  const hat = Math.exp(-(((b + 0.5) % 1) * 18)) * 0.5;
  const clap = ((Math.floor(b) % 2) === 1) ? Math.exp(-((b % 1) * 12)) * 0.6 : 0;
  const bass = 0.25 + 0.2 * Math.sin(b * 0.5);
  return { amp: Math.min(1, 0.12 + kick * 0.9 + hat * 0.6 + clap * 0.5 + bass * 0.2), hi: Math.min(1, hat + clap * 0.8), lo: Math.min(1, kick + bass) };
}

// ─── A mixer ───
export function makeMixer() {
  const X = { group: new THREE.Group(), knobs: [], faders: [], meters: [] };
  const body = new THREE.Mesh(new RoundedBoxGeometry(1.2, 0.18, 1.5, 6, 0.04), M.black); body.position.y = 0.09; body.castShadow = body.receiveShadow = true; X.group.add(body);
  const top = new THREE.Mesh(new RoundedBoxGeometry(1.14, 0.02, 1.44, 4, 0.01), M.anodized); top.position.y = 0.19; X.group.add(top);
  const mk = (x, z, ring) => {
    const g = new THREE.Group();
    const base = new THREE.Mesh(new THREE.CylinderGeometry(0.062, 0.066, 0.012, 40), M.rubber); g.add(base);
    const cap = new THREE.Mesh(new THREE.CylinderGeometry(0.048, 0.054, 0.05, 48), M.anodized); cap.position.y = 0.03; cap.castShadow = true; g.add(cap);
    const top = new THREE.Mesh(new THREE.CylinderGeometry(0.044, 0.048, 0.006, 48), M.alu); top.position.y = 0.058; g.add(top);
    const ptr = new THREE.Mesh(new THREE.BoxGeometry(0.006, 0.004, 0.034), M.chrome); ptr.position.set(0, 0.063, -0.017); g.add(ptr);
    const ringM = new THREE.Mesh(new THREE.TorusGeometry(0.064, 0.0035, 8, 48), M.glow(ring, 4)); ringM.rotation.x = Math.PI / 2; ringM.position.y = 0.008; g.add(ringM);
    const knob = new THREE.Group(); knob.add(cap, top, ptr); g.add(knob);
    g.position.set(x, 0.2, z); X.group.add(g); X.knobs.push({ g, knob, ring: ringM });
    return g;
  };
  const cols = [-0.32, 0.32];
  const rings = [0xdddddd, 0xf7b73c, 0x6fd66f, 0x4fb0ff, 0xf2487f];
  for (const cx of cols) for (let k = 0; k < 5; k++) mk(cx, -0.58 + k * 0.17, rings[k]);
  for (let k = 0; k < 2; k++) mk(0, -0.58 + k * 0.17, 0xdddddd);
  // Channel faders and the crossfader.
  const fader = (x, z, horizontal, len) => {
    const slot = new THREE.Mesh(new THREE.BoxGeometry(horizontal ? len : 0.012, 0.004, horizontal ? 0.012 : len), M.rubber); slot.position.set(x, 0.2, z); X.group.add(slot);
    const cap = new THREE.Group();
    const cb = new THREE.Mesh(new RoundedBoxGeometry(horizontal ? 0.07 : 0.1, 0.04, horizontal ? 0.1 : 0.07, 3, 0.008), M.black); cb.castShadow = true; cap.add(cb);
    const line = new THREE.Mesh(new THREE.BoxGeometry(horizontal ? 0.004 : 0.09, 0.004, horizontal ? 0.09 : 0.004), M.chrome); line.position.y = 0.0225; cap.add(line);
    cap.position.set(x, 0.22, z); X.group.add(cap);
    X.faders.push({ cap, x, z, horizontal, len });
    return cap;
  };
  fader(-0.32, 0.4, false, 0.32); fader(0.32, 0.4, false, 0.32); fader(0, 0.66, true, 0.7);
  // LED meters.
  for (const [mx, color] of [[-0.12, CYAN], [0.12, ORANGE]]) {
    const leds = [];
    for (let i = 0; i < 14; i++) {
      const led = new THREE.Mesh(new THREE.BoxGeometry(0.026, 0.006, 0.014), M.glow(i > 11 ? 0xf0384a : i > 8 ? AMBER : GREEN, 0));
      led.position.set(mx, 0.2, -0.35 + i * 0.022); X.group.add(led); leds.push(led);
    }
    X.meters.push(leds);
  }
  X.setMeter = (m, level) => { X.meters[m].forEach((l, i) => { const on = (i + 1) / 14 <= level; const c = i > 11 ? 0xf0384a : i > 8 ? AMBER : GREEN; if (l.material.isMeshBasicMaterial) { l.material.color.set(on ? c : 0x1c4a9a); l.material.opacity = on ? 1 : 0.35; } else { l.material.emissiveIntensity = on ? 5 : 0.05; l.material.emissive = new THREE.Color(c); } }); };
  return X;
}

// ─── Studio ───
export function studio(scene, renderer) {
  scene.background = new THREE.Color(0x050507);
  scene.fog = new THREE.Fog(0x050507, 6, 16);
  const floor = new THREE.Mesh(new THREE.CircleGeometry(30, 64), new THREE.MeshPhysicalMaterial({ color: 0x0d0d10, metalness: 0.15, roughness: 0.8, clearcoat: 0 }));
  floor.rotation.x = -Math.PI / 2; floor.position.y = -0.001; floor.receiveShadow = true; scene.add(floor);
  const key = new THREE.DirectionalLight(0xffffff, 1.9); key.position.set(2.5, 5, 3.2); key.castShadow = true;
  key.shadow.mapSize.set(2048, 2048); key.shadow.camera.left = -3; key.shadow.camera.right = 3; key.shadow.camera.top = 3; key.shadow.camera.bottom = -3; key.shadow.camera.near = 0.5; key.shadow.camera.far = 14; key.shadow.bias = -0.0004; key.shadow.radius = 4;
  scene.add(key);
  const rimA = new THREE.PointLight(CYAN, 6, 9, 1.6); rimA.position.set(-3, 1.6, -1.6); scene.add(rimA);
  const rimB = new THREE.PointLight(ORANGE, 6, 9, 1.6); rimB.position.set(3, 1.6, -1.6); scene.add(rimB);
  const fill = new THREE.HemisphereLight(0x223344, 0x050507, 0.5); scene.add(fill);
  return { key, rimA, rimB, floor };
}


// ─── Technical-illustration style: a blueprint ───
export const BP = { bg1: 0x1a5cc4, bg2: 0x0a3280, fill: 0x3b86f0, line: 0xf4f9ff, minor: 0x4f8ee0, major: 0x8db8f5 };
export const lineMats = [];
export function lineMat(width, opts = {}) {
  const m = new LineMaterial({ color: opts.color ?? BP.line, linewidth: width, transparent: true, opacity: opts.opacity ?? 0.95, dashed: !!opts.dashed, dashSize: opts.dash ?? 0.04, gapSize: opts.gap ?? 0.03, depthTest: false, side: THREE.DoubleSide });
  if (opts.dashed) { m.defines.USE_DASH = ''; m.dashed = true; }
  lineMats.push(m); return m;
}
export function lines2(positions, width, opts = {}) {
  const g = new LineSegmentsGeometry(); g.setPositions(positions);
  const l = new LineSegments2(g, lineMat(width, opts)); if (opts.dashed) l.computeLineDistances(); l.frustumCulled = false; l.userData.bpDone = true; return l;
}
/** Material helper: sets how strongly a "glowing" thing shines, in either style. */
export function setGlow(o, k) {
  const m = o.material; if (!m) return;
  if (m.isMeshBasicMaterial) { m.opacity = 0.12 + 0.88 * clamp01(k / 3); } else m.emissiveIntensity = k;
}
/** Turns every mesh under [root] into white line art over a translucent blue fill, as in a blueprint. */
export function blueprintify(root, { width = 1.5, fill = 0.14 } = {}) {
  const todo = []; root.traverse((o) => { if (o.isMesh && !o.userData.bpDone) todo.push(o); });
  for (const m of todo) {
    m.userData.bpDone = true; m.castShadow = m.receiveShadow = false;
    const old = Array.isArray(m.material) ? m.material[0] : m.material;
    if (m.isInstancedMesh) { m.material = new THREE.MeshBasicMaterial({ color: 0xffffff }); continue; }
    const glowC = old.userData?.glow;
    const isGlass = old.transmission > 0.5;
    m.material = new THREE.MeshBasicMaterial({ color: glowC ?? BP.fill, transparent: true, opacity: glowC ? 1 : isGlass ? 0.05 : fill, depthWrite: false, side: THREE.DoubleSide, polygonOffset: true, polygonOffsetFactor: 1, polygonOffsetUnits: 1 });
    if (glowC) continue;
    const eg = new THREE.EdgesGeometry(m.geometry, 14);
    if (eg.attributes.position.count === 0) continue;
    const lg = new LineSegmentsGeometry().fromEdgesGeometry(eg);
    const ls = new LineSegments2(lg, lineMat(width)); ls.userData.bpDone = true; ls.frustumCulled = false; m.add(ls);
  }
}
/** Concentric rings on a record, a label and a spindle hole: the drawing of a record. */
export function recordLines(radius, y, parent) {
  const segs = 96; const pts = [];
  const ring = (r) => { for (let i = 0; i < segs; i++) { const a = (i / segs) * Math.PI * 2, b = ((i + 1) / segs) * Math.PI * 2; pts.push(Math.cos(a) * r, y, Math.sin(a) * r, Math.cos(b) * r, y, Math.sin(b) * r); } };
  for (let r = radius * 0.97; r > radius * 0.4; r -= radius * 0.055) ring(r);
  const grooves = lines2(new Float32Array(pts), 0.9, { opacity: 0.6 }); parent.add(grooves);
  const p2 = []; const ring2 = (r) => { for (let i = 0; i < segs; i++) { const a = (i / segs) * Math.PI * 2, b = ((i + 1) / segs) * Math.PI * 2; p2.push(Math.cos(a) * r, y, Math.sin(a) * r, Math.cos(b) * r, y, Math.sin(b) * r); } };
  ring2(radius * 0.34); ring2(radius * 0.03);
  parent.add(lines2(new Float32Array(p2), 1.6));
}
/** The paper: a deep blue with a fine grid and a heavier one, darker at the corners. */
export function blueprintTexture(W, H) {
  const c = document.createElement('canvas'); c.width = W; c.height = H; const g = c.getContext('2d');
  const grad = g.createRadialGradient(W / 2, H / 2, H * 0.1, W / 2, H / 2, Math.hypot(W, H) * 0.62);
  grad.addColorStop(0, '#' + BP.bg1.toString(16).padStart(6, '0')); grad.addColorStop(1, '#' + BP.bg2.toString(16).padStart(6, '0')); g.fillStyle = grad; g.fillRect(0, 0, W, H);
  const step = Math.round(H / 36);
  for (let x = 0, i = 0; x <= W; x += step, i++) { g.strokeStyle = i % 5 === 0 ? 'rgba(160,200,255,0.28)' : 'rgba(160,200,255,0.11)'; g.lineWidth = i % 5 === 0 ? 1.3 : 1; g.beginPath(); g.moveTo(x, 0); g.lineTo(x, H); g.stroke(); }
  for (let y = 0, i = 0; y <= H; y += step, i++) { g.strokeStyle = i % 5 === 0 ? 'rgba(160,200,255,0.28)' : 'rgba(160,200,255,0.11)'; g.lineWidth = i % 5 === 0 ? 1.3 : 1; g.beginPath(); g.moveTo(0, y); g.lineTo(W, y); g.stroke(); }
  const t = new THREE.CanvasTexture(c); t.colorSpace = THREE.SRGBColorSpace; return t;
}
