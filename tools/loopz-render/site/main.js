import * as THREE from 'three';
import { RoomEnvironment } from 'three/addons/environments/RoomEnvironment.js';
import { EffectComposer } from 'three/addons/postprocessing/EffectComposer.js';
import { RenderPass } from 'three/addons/postprocessing/RenderPass.js';
import { UnrealBloomPass } from 'three/addons/postprocessing/UnrealBloomPass.js';
import { OutputPass } from 'three/addons/postprocessing/OutputPass.js';
import { loadAssets, studio, blueprintify, blueprintTexture, lineMats, lines2, BP, STYLE } from './lib.js';
STYLE.bp = new URLSearchParams(location.search).get('style') !== 'studio';
import { SCENES } from './scenes.js';

const q = new URLSearchParams(location.search);
const name = q.get('scene') || 'banner';
const style = q.get('style') || 'blueprint';
const W = parseInt(q.get('w') || '1600'), H = parseInt(q.get('h') || '500');
const BPS = style === 'blueprint';

await loadAssets();
const renderer = new THREE.WebGLRenderer({ antialias: true, preserveDrawingBuffer: true });
renderer.setPixelRatio(1);
renderer.setSize(W, H);
renderer.shadowMap.enabled = !BPS;
renderer.shadowMap.type = THREE.PCFSoftShadowMap;
renderer.toneMapping = BPS ? THREE.NoToneMapping : THREE.ACESFilmicToneMapping;
renderer.toneMappingExposure = 0.95;
document.body.appendChild(renderer.domElement);

const scene = new THREE.Scene();
scene.environment = new THREE.PMREMGenerator(renderer).fromScene(new RoomEnvironment(), 0.04).texture;
scene.environmentIntensity = 0.45;
const lights = studio(scene, renderer);
const camera = new THREE.PerspectiveCamera(30, W / H, 0.05, 100);
// Remember what the scenes look at, so the blueprint style can flatten the perspective around it.
const target = new THREE.Vector3(); const realLookAt = camera.lookAt.bind(camera);
camera.lookAt = (x, y, z) => { if (x && x.isVector3) target.copy(x); else target.set(x, y, z); realLookAt(target); };

const def = SCENES[name];
const callouts = [];
const ctx = { THREE, scene, camera, lights, W, H, renderer, blueprint: BPS, callout: (i, p, a = 1, slot) => { callouts[i] = { p, a, slot: slot ?? i }; } };
const S = def.setup(ctx);
const baseFov = camera.fov;

// ─── The drawing: line art on blue paper ───
let overlay, overlayCam, dyn = [];
if (BPS) {
  scene.fog = null; lights.floor.visible = false;
  scene.background = blueprintTexture(W, H);
  scene.traverse((o) => { if (o.isPoints && !o.userData.keep) o.visible = false; });
  blueprintify(scene, { width: def.line ?? 1.5, fill: def.fill ?? 0.14 });
  // Overlay: the frame of the sheet, and the call-outs.
  overlay = new THREE.Scene(); overlayCam = new THREE.OrthographicCamera(0, W, 0, H, -1, 1);
  const rect = (m, w2) => { const x0 = m, y0 = m, x1 = W - m, y1 = H - m; return [x0, y0, 0, x1, y0, 0, x1, y0, 0, x1, y1, 0, x1, y1, 0, x0, y1, 0, x0, y1, 0, x0, y0, 0]; };
  overlay.add(lines2(new Float32Array(rect(12)), 2.6)); overlay.add(lines2(new Float32Array(rect(20)), 1.2, { opacity: 0.8 }));
  const ticks = []; for (const f of [0.25, 0.5, 0.75]) { const x = W * f, y = H * f; ticks.push(x, 12, 0, x, 20, 0, x, H - 20, 0, x, H - 12, 0, 12, y, 0, 20, y, 0, W - 20, y, 0, W - 12, y, 0); }
  overlay.add(lines2(new Float32Array(ticks), 1.2, { opacity: 0.8 }));
  if (def.titleBlock !== false) { const bw = Math.min(360, W * 0.3), bh = 58, x0 = W - 20 - bw, y0 = H - 20 - bh; overlay.add(lines2(new Float32Array([x0, y0, 0, W - 20, y0, 0, W - 20, y0, 0, W - 20, H - 20, 0, W - 20, H - 20, 0, x0, H - 20, 0, x0, H - 20, 0, x0, y0, 0, x0 + bw * 0.62, y0, 0, x0 + bw * 0.62, H - 20, 0, x0, y0 + bh / 2, 0, W - 20, y0 + bh / 2, 0]), 1.3, { opacity: 0.9 })); }
  // Call-outs: a ring in the right margin, a leader to the part.
  for (let i = 0; i < 14; i++) { const leader = lines2(new Float32Array([0, 0, 0, 1, 1, 0]), 1.3); const ring = lines2(new Float32Array(32 * 6), 1.6); const dot = lines2(new Float32Array(16 * 6), 3); leader.visible = ring.visible = dot.visible = false; overlay.add(leader, ring, dot); dyn.push({ leader, ring, dot }); }
}

function circle(cx, cy, r, n) { const a = []; for (let i = 0; i < n; i++) { const t0 = (i / n) * Math.PI * 2, t1 = ((i + 1) / n) * Math.PI * 2; a.push(cx + Math.cos(t0) * r, cy + Math.sin(t0) * r, 0, cx + Math.cos(t1) * r, cy + Math.sin(t1) * r, 0); } return new Float32Array(a); }
function updateCallouts() {
  const v = new THREE.Vector3(); const slots = def.slots ?? 12;
  dyn.forEach((d, i) => {
    const c = callouts[i];
    if (!c || !c.p || c.a < 0.01) { d.leader.visible = d.ring.visible = d.dot.visible = false; return; }
    v.copy(c.p).project(camera);
    const px = (v.x * 0.5 + 0.5) * W, py = (-v.y * 0.5 + 0.5) * H;
    const rx = W - 62, ry = 70 + (H - 220) * ((c.slot ?? i) / Math.max(1, slots - 1));
    const set = (obj, pts) => { obj.geometry.setPositions(pts); obj.material.opacity = 0.95 * c.a; obj.visible = true; };
    set(d.leader, new Float32Array([px, py, 0, rx - 60, ry, 0, rx - 60, ry, 0, rx - 15, ry, 0]));
    set(d.ring, circle(rx, ry, 15, 32));
    set(d.dot, circle(px, py, 3.5, 12));
    d.dot.visible = true;
  });
}

const composer = new EffectComposer(renderer);
composer.setSize(W, H);
composer.addPass(new RenderPass(scene, camera));
if (BPS) { const ov = new RenderPass(overlay, overlayCam); ov.clear = false; ov.clearDepth = true; composer.addPass(ov); }
const bloom = new UnrealBloomPass(new THREE.Vector2(W, H), BPS ? (def.bpBloom ?? 0.28) : (def.bloom ?? 0.55), 0.5, BPS ? 0.86 : 0.88);
composer.addPass(bloom);
composer.addPass(new OutputPass());
lineMats.forEach((m) => m.resolution.set(W, H));

window.info = { duration: def.duration, fps: def.fps };
window.frame = (t) => {
  S.frame(t);
  if (BPS) {
    // Flatten the perspective: a long lens from far away, around the point the scene looks at.
    const k = Math.tan(THREE.MathUtils.degToRad(baseFov / 2)) / Math.tan(THREE.MathUtils.degToRad((def.ortho ?? 9) / 2));
    const dir = camera.position.clone().sub(target).multiplyScalar(k);
    camera.position.copy(target).add(dir); camera.fov = def.ortho ?? 9; camera.updateProjectionMatrix(); realLookAt(target);
    camera.updateMatrixWorld(true);
    updateCallouts();
  }
  composer.render();
};
window.big = () => { const out=[]; scene.traverse(o=>{ if(o.isMesh&&!o.isLineSegments2){ const b=new THREE.Box3().setFromObject(o); const sz=b.getSize(new THREE.Vector3()); if(true) out.push([o.name||o.parent?.name||o.type,o.geometry.type,sz.toArray().map(v=>+v.toFixed(2))]); } }); return out; };
window.hideRange = (a,b) => { let i=0; scene.traverse(o=>{ if(o.isMesh&&!o.isLineSegments2){ if(i>=a&&i<b) o.visible=false; i++; } }); };
window.ready = true; window.dbg = () => ({ pos: camera.position.toArray(), fov: camera.fov, target: target.toArray(), baseFov, aspect: camera.aspect });
