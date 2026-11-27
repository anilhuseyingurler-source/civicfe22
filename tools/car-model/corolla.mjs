import { NodeIO, getBounds, PropertyType } from '@gltf-transform/core';
import { ALL_EXTENSIONS, KHRMaterialsClearcoat } from '@gltf-transform/extensions';
import { dedup, weld, simplifyPrimitive, prune, flatten, transformMesh, compactPrimitive } from '@gltf-transform/functions';
import { MeshoptSimplifier } from 'meshoptimizer';
import { addStudio } from './studio.mjs';
import { fileURLToPath } from 'node:url';
import { dirname, resolve } from 'node:path';
import { mkdirSync } from 'node:fs';

// Builds the downloadable Toyota Corolla (build/corolla.glb) from the Sketchfab download. See README.md.
//   node corolla.mjs [input.glb] [output.glb] [ratio]
// ratio: share of triangles kept for the parts other than the body paint (default 0.3).
const here = dirname(fileURLToPath(import.meta.url));
const [, , inp = resolve(here, 'input/toyota_corolla.glb'), out = resolve(here, 'build/corolla.glb'), ratioArg] = process.argv;
mkdirSync(dirname(out), { recursive: true });
const io = new NodeIO().registerExtensions(ALL_EXTENSIONS);
const doc = await io.read(inp);
const root = doc.getRoot();
const scene = root.listScenes()[0];

// 1. Body paint: stable name and a clear coat, so the app can recolour it like real car paint.
const paint = root.listMaterials().find((m) => m.getName() === 'body');
if (!paint) throw new Error('paint material not found');
paint.setName('paint').setMetallicFactor(0.1).setRoughnessFactor(0.2);
const cc = doc.createExtension(KHRMaterialsClearcoat);
paint.setExtension('KHR_materials_clearcoat', cc.createClearcoat().setClearcoatFactor(1).setClearcoatRoughnessFactor(0.03));

// 2. The same size as the Avanza (4.7 m long, so the app's camera fits every car alike), wheels on the floor
// (y = 0), centred, front facing +Z (the download faces -Z). Then every part's placement is baked into its
// vertices: positions below are in metres in this frame, and each wheel turns about its own axle.
const b0 = getBounds(scene);
const k = 4.7 / (b0.max[2] - b0.min[2]);
const wrap = doc.createNode('corolla');
for (const n of scene.listChildren()) { scene.removeChild(n); wrap.addChild(n); }
scene.addChild(wrap);
wrap.setScale([k, k, k]).setRotation([0, 1, 0, 0]);
let b = getBounds(scene);
wrap.setTranslation([-(b.min[0] + b.max[0]) / 2, -b.min[1], -(b.min[2] + b.max[2]) / 2]);
await doc.transform(flatten());
for (const n of scene.listChildren()) {
  const mesh = n.getMesh(); if (!mesh) continue;
  transformMesh(mesh, n.getWorldMatrix());
  n.setTranslation([0, 0, 0]).setRotation([0, 0, 0, 1]).setScale([1, 1, 1]);
}

// 3. Lighter geometry for head units (the reflection draws the car a second time). The body paint is only thinned
// out where its surface is flat to within PAINT_ERROR (relative to the car's size): more than that bends its large,
// glossy panels into visible dents.
const PAINT_RATIO = 0.5, PAINT_ERROR = 0.0004;
// (Materials aren't merged: the parts are told apart by their material names below.)
await doc.transform(dedup({ propertyTypes: [PropertyType.ACCESSOR, PropertyType.MESH] }), weld());
await MeshoptSimplifier.ready;
for (const mesh of root.listMeshes()) for (const prim of mesh.listPrimitives()) {
  if (prim.getMaterial() === paint) simplifyPrimitive(prim, { simplifier: MeshoptSimplifier, ratio: PAINT_RATIO, error: PAINT_ERROR });
  else simplifyPrimitive(prim, { simplifier: MeshoptSimplifier, ratio: Number(ratioArg ?? 0.3), error: 0.001 });
}
await doc.transform(prune());

/** Each triangle's middle (x, y, z), for the parts found by position below. */
function middle(pos, idx, t) {
  const c = [0, 0, 0];
  for (let q = 0; q < 3; q++) for (let j = 0; j < 3; j++) c[j] += pos[idx[t + q] * 3 + j] / 3;
  return c;
}

/**
 * Moves the triangles of [prim] for which [take] is true into a new primitive (same vertices), returned; null when
 * there are none. The rest stay in [prim].
 */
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

// 4. Wheels: the app spins every node named rim or tyre about its x axis (through the middle of its box) and steers
// the front ones. The download's four rims are parts of their own (silver, about 0.51 m across); each rim's chrome
// centre cap joins it, and its tyre (the black rubber 0.21-0.36 m from the axle, across the tyre's width, inside
// out to just past the rim's face) is cut out of the shared black parts.
const rimNodes = scene.listChildren().filter((n) => {
  if (n.getMesh()?.listPrimitives()[0]?.getMaterial()?.getName() !== 'silver') return false;
  const bb = getBounds(n);
  return bb.max[0] - bb.min[0] < 0.2 && bb.max[1] - bb.min[1] > 0.45;
});
if (rimNodes.length !== 4) throw new Error('expected 4 rims, found ' + rimNodes.length);
for (const rn of rimNodes) {
  const bb = getBounds(rn);
  const c = [0, 1, 2].map((j) => (bb.min[j] + bb.max[j]) / 2);
  const side = Math.sign(c[0]); // +1: the wheel's outer face looks towards +x
  const across = (p) => (p[0] - c[0]) * side; // + outwards
  const radius = (p) => Math.hypot(p[1] - c[1], p[2] - c[2]);
  const rimMesh = rn.getMesh().setName('rim');
  for (const p of rimMesh.listPrimitives()) p.setMaterial(p.getMaterial());
  for (const p of prims('chrome')) {
    const cap = split(p, (m) => radius(m) < 0.1 && across(m) > -0.02 && across(m) < 0.12);
    if (cap) rimMesh.addPrimitive(cap);
  }
  rn.setName('rim');
  const tyreMesh = doc.createMesh('tyre');
  for (const p of prims('material')) {
    const t = split(p, (m) => radius(m) > 0.21 && radius(m) < 0.36 && across(m) > -0.24 && across(m) < 0.09);
    if (t) tyreMesh.addPrimitive(t);
  }
  if (!tyreMesh.listPrimitives().length) throw new Error('no tyre at ' + c.map((v) => v.toFixed(2)));
  scene.addChild(doc.createNode('tyre').setMesh(tyreMesh));
  console.log('wheel at', c.map((v) => v.toFixed(3)).join(', '), 'diameter', (bb.max[1] - bb.min[1]).toFixed(3), 'm');
}
// The rims share one silver material with the brake discs: the rims get their own, a light silver.
const rim = doc.createMaterial('rim').setBaseColorFactor([0.8, 0.8, 0.81, 1]).setMetallicFactor(1).setRoughnessFactor(0.35);
for (const rn of rimNodes) for (const p of rn.getMesh().listPrimitives()) if (p.getMaterial()?.getName() === 'silver') p.setMaterial(rim);
// The tyres: matte rubber, a little lighter than black so the sidewall reads.
const tyre = doc.createMaterial('tyre').setBaseColorFactor([0.035, 0.035, 0.035, 1]).setMetallicFactor(0).setRoughnessFactor(0.85);
for (const n of scene.listChildren()) if (n.getName() === 'tyre') for (const p of n.getMesh().listPrimitives()) p.setMaterial(tyre);

// 5. Lamps get their own materials, so the app can light them when the head unit says the lights are on: the
// chrome reflectors behind the headlight glass, the fog lights low in the front bumper, and the red tail-light
// glass (its lower part, the bumper reflectors, stays unlit).
const LAMPS = {
  headlight: { from: 'chrome', at: (p) => p[2] > 1.6 && p[1] > 0.55 && p[1] < 0.95 && Math.abs(p[0]) > 0.4 && Math.abs(p[0]) < 0.95 },
  foglight: { from: 'chrome', at: (p) => p[2] > 1.85 && p[1] > 0.3 && p[1] < 0.5 && Math.abs(p[0]) > 0.6 },
  taillight: { from: 'r_glass', at: (p) => p[2] < -1.8 && p[1] > 0.6 },
};
for (const [name, l] of Object.entries(LAMPS)) {
  let mat = null, tris = 0;
  for (const p of prims(l.from)) {
    const lit = split(p, l.at); if (!lit) continue;
    mat ??= p.getMaterial().clone().setName(name);
    lit.setMaterial(mat);
    p.listParents().find((x) => x.propertyType === 'Mesh').addPrimitive(lit);
    tris += lit.getIndices().getCount() / 3;
  }
  if (!tris) throw new Error('no ' + name + ' found');
  console.log(name + ':', tris, 'triangles');
}
// Parts the cuts above left empty go (an empty part has no bounds, which some readers refuse).
for (const mesh of root.listMeshes()) for (const p of mesh.listPrimitives()) if (!p.getIndices()?.getCount()) p.dispose();
for (const n of scene.listChildren()) if (n.getMesh() && !n.getMesh().listPrimitives().length) n.dispose();
// Each part keeps only its own vertices: a part cut out of another still shared all of that one's, so its bounds
// (which the app turns each wheel about) covered the whole of the original part.
for (const mesh of root.listMeshes()) for (const p of mesh.listPrimitives()) compactPrimitive(p);
await doc.transform(prune());
b = getBounds(scene);

// 6.-9. Reflection, studio floors, lane lines and the route path material (studio.mjs).
await addStudio(doc);

let tris = 0;
for (const n of scene.listChildren()) n.traverse((c) => {
  for (const p of c.getMesh()?.listPrimitives() ?? []) tris += (p.getIndices()?.getCount() ?? 0) / 3;
});
await io.write(out, doc);
console.log('car bounds', b.min.map((x) => x.toFixed(3)), b.max.map((x) => x.toFixed(3)), 'drawn tris incl. mirror', tris, 'materials', root.listMaterials().length);
