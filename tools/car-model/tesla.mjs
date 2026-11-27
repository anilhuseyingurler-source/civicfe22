import { NodeIO, getBounds, PropertyType } from '@gltf-transform/core';
import { ALL_EXTENSIONS, KHRMaterialsClearcoat } from '@gltf-transform/extensions';
import { dedup, weld, simplifyPrimitive, prune, flatten, transformMesh, compactPrimitive } from '@gltf-transform/functions';
import { MeshoptSimplifier } from 'meshoptimizer';
import { addStudio } from './studio.mjs';
import { fileURLToPath } from 'node:url';
import { dirname, resolve } from 'node:path';
import { mkdirSync } from 'node:fs';

// Builds the built-in Tesla Model 3 (app/src/main/assets/models/tesla.glb) from the Sketchfab download. See README.md.
//   node tesla.mjs [input.glb] [output.glb] [ratio]
// ratio: share of triangles kept for the exterior parts other than the body paint (default 0.2); the interior keeps
// INTERIOR_RATIO of that.
const here = dirname(fileURLToPath(import.meta.url));
const [, , inp = resolve(here, 'input/tesla_model_3.glb'), out = resolve(here, '../../app/src/main/assets/models/tesla.glb'), ratioArg] = process.argv;
mkdirSync(dirname(out), { recursive: true });
const io = new NodeIO().registerExtensions(ALL_EXTENSIONS);
const doc = await io.read(inp);
const root = doc.getRoot();
const scene = root.listScenes()[0];
const mats = (name) => root.listMaterials().filter((m) => m.getName() === name);
const mat = (name) => { const m = mats(name)[0]; if (!m) throw new Error('material not found: ' + name); return m; };

// 1. Body paint: stable name and a clear coat, so the app can recolour it like real car paint. The download's one
// bright green scrap (primary.004, a few triangles by the rear door) goes.
const paint = mat('primary');
paint.setName('paint').setBaseColorFactor([0.9, 0.9, 0.9, 1]).setMetallicFactor(0.1).setRoughnessFactor(0.2);
const cc = doc.createExtension(KHRMaterialsClearcoat);
// A softer clear coat than the other cars' (1, 0.03): mirror-smooth, it shows the studio as bright and dark patches all
// over this car's curved hood and wings.
paint.setExtension('KHR_materials_clearcoat', cc.createClearcoat().setClearcoatFactor(0.6).setClearcoatRoughnessFactor(0.15));
for (const m of mats('primary.004')) for (const p of m.listParents()) if (p.propertyType === 'Primitive') p.dispose();
// The windows: tinted, and matte enough (roughness 0.6, like the other cars' glass) that the studio's light panels don't
// show in them as bright white smears; the download's glass is near mirror-smooth (0.11).
for (const m of [...mats('glass.0'), ...mats('glass.1')]) m.setBaseColorFactor([0, 0, 0, 0.75]).setMetallicFactor(0).setRoughnessFactor(0.6);
// Several lamps glow in the download (some left on, some off): none glows until the app lights it.
for (const m of root.listMaterials()) m.setEmissiveFactor([0, 0, 0]);

// 2. The same size as the other cars (4.7 m long, so the app's camera fits every car alike), wheels on the floor
// (y = 0), centred. The download already faces +Z. Then every part's placement is baked into its vertices: positions
// below are in metres in this frame, and each wheel turns about its own axle.
const b0 = getBounds(scene);
const k = 4.7 / (b0.max[2] - b0.min[2]);
const wrap = doc.createNode('tesla');
for (const n of scene.listChildren()) { scene.removeChild(n); wrap.addChild(n); }
scene.addChild(wrap);
wrap.setScale([k, k, k]);
let b = getBounds(scene);
wrap.setTranslation([-(b.min[0] + b.max[0]) / 2, -b.min[1], -(b.min[2] + b.max[2]) / 2]);
await doc.transform(flatten());
for (const n of scene.listChildren()) {
  const mesh = n.getMesh(); if (!mesh) continue;
  transformMesh(mesh, n.getWorldMatrix());
  n.setTranslation([0, 0, 0]).setRotation([0, 0, 0, 1]).setScale([1, 1, 1]);
}

// 3. Lighter geometry for head units (the reflection draws the car a second time). The body paint keeps every
// triangle: thinning it out, even where it looks flat, leaves blotchy patches in the glossy hood and wings. The cabin,
// seen only through tinted glass, keeps far fewer triangles than the outside.
const RATIO = Number(ratioArg ?? 0.2), INTERIOR_RATIO = 0.25;
const INTERIOR = new Set(['Seat_Leather_white.0', 'movsteer_1.0.1', 'movsteer_1.0.0', 'dvorright.0', 'Putih.0', 'Plastic.0',
  'Carpet.0', 'Carpet_Light.0', 'belt.0', 'texture_Buttons.0', 'LCDs.0', 'mirror_inside.0', 'satin_red.0', 'suspensi.0', 'suspensi.1']);
await doc.transform(dedup({ propertyTypes: [PropertyType.ACCESSOR, PropertyType.MESH] }), weld());
await MeshoptSimplifier.ready;
// The wheels and hubs are small on screen: their fine spokes and bolts keep WHEEL_RATIO, with a looser error.
const WHEEL_RATIO = 0.12, WHEEL = /^(wheels\.|hub_)/;
const FULL = new Set(['glass.0', 'glass.1', 'black_lights.0', 'JUST_BLACK.0', 'hitam.0', 'front_black.0']);
for (const mesh of root.listMeshes()) for (const prim of mesh.listPrimitives()) {
  const name = prim.getMaterial()?.getName() ?? '';
  // The glass and the black trim around it keep every triangle too: thinned out, the long straight window edges
  // turn wavy.
  if (prim.getMaterial() === paint || FULL.has(name)) continue;
  if (WHEEL.test(name)) simplifyPrimitive(prim, { simplifier: MeshoptSimplifier, ratio: WHEEL_RATIO, error: 0.003 });
  else simplifyPrimitive(prim, { simplifier: MeshoptSimplifier, ratio: INTERIOR.has(name) ? RATIO * INTERIOR_RATIO : RATIO, error: 0.001 });
}
await doc.transform(prune());

/** Each triangle's middle (x, y, z). */
function middle(pos, idx, t) {
  const c = [0, 0, 0];
  for (let q = 0; q < 3; q++) for (let j = 0; j < 3; j++) c[j] += pos[idx[t + q] * 3 + j] / 3;
  return c;
}

/** Moves the triangles of [prim] for which [take] is true into a new primitive (returned, or null when none). */
function split(prim, take) {
  const pos = prim.getAttribute('POSITION').getArray(), idx = prim.getIndices().getArray();
  const yes = [], no = [];
  for (let t = 0; t < idx.length; t += 3) (take(middle(pos, idx, t)) ? yes : no).push(idx[t], idx[t + 1], idx[t + 2]);
  if (!yes.length) return null;
  const Arr = idx.constructor;
  prim.setIndices(prim.getIndices().clone().setArray(new Arr(no)));
  const moved = prim.clone();
  moved.setIndices(prim.getIndices().clone().setArray(new Arr(yes)));
  return moved;
}

const prims = (matName) => scene.listChildren().flatMap((n) => (n.getMesh()?.listPrimitives() ?? [])
  .filter((p) => p.getMaterial()?.getName() === matName));
const centre = (prim) => {
  const a = prim.getAttribute('POSITION'), lo = [Infinity, Infinity, Infinity], hi = [-Infinity, -Infinity, -Infinity];
  const pos = a.getArray(), idx = prim.getIndices().getArray();
  for (const i of idx) for (let j = 0; j < 3; j++) { lo[j] = Math.min(lo[j], pos[i * 3 + j]); hi[j] = Math.max(hi[j], pos[i * 3 + j]); }
  return [0, 1, 2].map((j) => (lo[j] + hi[j]) / 2);
};

// 4. Wheels: the app spins every node named rim or tyre about its x axis (through the middle of its box) and steers
// the front ones. In the download each wheel part holds a whole axle (both sides): the rim (wheels.6), its inner
// barrel (wheels.4) and centre cap (wheels.1), and the tyre's sidewall (wheels.2) and tread (wheels.3). Each is cut
// into its four corners. The brake calipers (wheels.0) and hubs stay put.
const RIM = ['wheels.6', 'wheels.4', 'wheels.1'], TYRE = ['wheels.2', 'wheels.3'];
const corners = [[1, 1], [-1, 1], [1, -1], [-1, -1]]; // [side (x), axle (z)]
for (const [kind, parts] of [['rim', RIM], ['tyre', TYRE]]) {
  for (const [sx, sz] of corners) {
    const mesh = doc.createMesh(kind);
    for (const name of parts) for (const p of prims(name)) {
      const cut = split(p, (m) => Math.sign(m[0]) === sx && Math.sign(m[2]) === sz);
      if (cut) mesh.addPrimitive(cut);
    }
    if (!mesh.listPrimitives().length) throw new Error(`no ${kind} at side ${sx}, axle ${sz}`);
    scene.addChild(doc.createNode(kind).setMesh(mesh));
  }
}
for (const n of scene.listChildren()) if (n.getName() === 'tyre') {
  const bb = getBounds(n);
  console.log('wheel at', [0, 1, 2].map((j) => ((bb.min[j] + bb.max[j]) / 2).toFixed(3)).join(', '), 'diameter', (bb.max[1] - bb.min[1]).toFixed(3), 'm');
}

// 5. Lamps get their own materials, so the app can light them when the head unit says the lights are on. The download
// names its lamps: the headlights (left/right_front_light, plus the foglight_* lenses inside the headlight clusters),
// the fog lights low in the front bumper (the other foglight_* parts), and the tail lights (left/right_rear_light and
// the high brake light above the rear window; the brake strip across the boot lid stays unlit).
const LOW = 0.45; // m: lamps lower than this in the front are fog lights
const lamp = {};
const lampMat = (name, from) => (lamp[name] ??= from.clone().setName(name));
const assign = (fromName, name, when = () => true) => {
  let n = 0;
  for (const p of prims(fromName)) if (when(centre(p))) { p.setMaterial(lampMat(name, p.getMaterial())); n++; }
  return n;
};
let found = 0;
found += assign('left_front_light', 'headlight') + assign('right_front_light', 'headlight');
for (const f of ['foglight_l', 'foglight_r']) {
  found += assign(f, 'headlight', (c) => c[1] >= LOW);
  found += assign(f, 'foglight', (c) => c[1] < LOW);
}
found += assign('left_rear_light', 'taillight') + assign('right_rear_light', 'taillight');
found += assign('breaklight_l', 'taillight', (c) => c[1] > 1.0);
for (const name of ['headlight', 'foglight', 'taillight']) if (!lamp[name]) throw new Error('no ' + name + ' found');
console.log('lamp parts:', found);

// Parts the cuts above left empty go (an empty part has no bounds, which some readers refuse).
for (const mesh of root.listMeshes()) for (const p of mesh.listPrimitives()) if (!p.getIndices()?.getCount()) p.dispose();
for (const n of scene.listChildren()) if (n.getMesh() && !n.getMesh().listPrimitives().length) n.dispose();
// Each part keeps only its own vertices, so a wheel's bounds (which the app turns it about) are its own.
for (const mesh of root.listMeshes()) for (const p of mesh.listPrimitives()) compactPrimitive(p);
await doc.transform(prune());
b = getBounds(scene);

// 6.-9. Reflection, studio floors, lane lines and the route path material (studio.mjs). The reflection is faint (7 %)
// and this car is heavy, so it keeps less of the geometry than the other cars' (a third of their share), and the
// cabin is left out of it (seen from below the floor, the body hides it).
await addStudio(doc, {
  mirrorRatio: 0.12, mirrorError: 0.01,
  mirrorSkip: (mesh) => mesh.listPrimitives().every((p) => INTERIOR.has(p.getMaterial()?.getName())),
});

let tris = 0;
for (const n of scene.listChildren()) n.traverse((c) => {
  for (const p of c.getMesh()?.listPrimitives() ?? []) tris += (p.getIndices()?.getCount() ?? 0) / 3;
});
await io.write(out, doc);
console.log('car bounds', b.min.map((x) => x.toFixed(3)), b.max.map((x) => x.toFixed(3)), 'drawn tris incl. mirror', tris, 'materials', root.listMaterials().length);
