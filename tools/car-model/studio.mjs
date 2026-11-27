import { KHRMaterialsUnlit, KHRTextureTransform } from '@gltf-transform/extensions';
import { simplifyPrimitive } from '@gltf-transform/functions';
import { MeshoptSimplifier } from 'meshoptimizer';
import { floorPixels, lanePixels, laneFade, pathPixels, png, FLOOR_SIZE, LANE_NEAR, LANE_FAR, DASH_M } from './floor.mjs';

// The parts every car model shares, added after the car itself is ready (front facing +Z, wheels on y = 0,
// centred): its reflection, the studio floors, the lane lines and the route path material. See README.md.
// Options for a heavy car's reflection (the defaults are what the Avanza and Corolla use):
//   mirrorRatio, mirrorError: how much of the geometry the reflection keeps, and how far it may stray (simplifyPrimitive)
//   mirrorSkip(mesh): parts left out of the reflection (e.g. the cabin, hidden by the body seen from below the floor)
export async function addStudio(doc, { mirrorRatio = 0.35, mirrorError = 0.004, mirrorSkip = () => false } = {}) {
  const root = doc.getRoot();
  const scene = root.listScenes()[0];
  await MeshoptSimplifier.ready;

  // 4. Reflection: the opaque parts again, mirrored under the floor (glass and lights would show through it).
  // The reflection is faint (7 %), so it gets its own, much lighter copy of the geometry.
  const mirror = doc.createNode('mirror').setScale([1, -1, 1]);
  for (const n of scene.listChildren()) {
    const mesh = n.getMesh();
    if (!mesh || mesh.listPrimitives().some((p) => p.getMaterial()?.getAlphaMode() !== 'OPAQUE') || mirrorSkip(mesh)) continue;
    const copy = doc.createMesh('mirror_' + mesh.getName());
    for (const prim of mesh.listPrimitives()) {
      const c = prim.clone();
      for (const sem of c.listSemantics()) c.setAttribute(sem, c.getAttribute(sem).clone());
      c.setIndices(c.getIndices().clone());
      copy.addPrimitive(simplifyPrimitive(c, { simplifier: MeshoptSimplifier, ratio: mirrorRatio, error: mirrorError }));
    }
    mirror.addChild(
      doc.createNode('mirror_' + n.getName()).setMesh(copy)
        .setTranslation(n.getTranslation()).setRotation(n.getRotation()).setScale(n.getScale()),
    );
  }
  scene.addChild(mirror);

  // 5. Studio floors (night / day), unlit and blended, drawn over the reflection.
  const unlit = doc.createExtension(KHRMaterialsUnlit);
  const buffer = root.listBuffers()[0];
  const h = FLOOR_SIZE / 2;
  const pos = doc.createAccessor().setType('VEC3').setBuffer(buffer).setArray(new Float32Array([-h, 0, -h, h, 0, -h, h, 0, h, -h, 0, h]));
  const uv = doc.createAccessor().setType('VEC2').setBuffer(buffer).setArray(new Float32Array([0, 0, 1, 0, 1, 1, 0, 1]));
  const nrm = doc.createAccessor().setType('VEC3').setBuffer(buffer).setArray(new Float32Array([0, 1, 0, 0, 1, 0, 0, 1, 0, 0, 1, 0]));
  const idx = doc.createAccessor().setType('SCALAR').setBuffer(buffer).setArray(new Uint16Array([0, 2, 1, 0, 3, 2]));
  // The beams layer sits just above the night floor and is shown only while the lights are on.
  for (const [name, kind, y] of [['floor_dark', 'dark', 0], ['floor_light', 'light', 0], ['floor_beams', 'beams', 0.003]]) {
    const N = 512;
    const tex = doc.createTexture(name).setMimeType('image/png').setImage(png(N, floorPixels(N, kind)));
    const mat = doc.createMaterial(name).setBaseColorTexture(tex).setAlphaMode('BLEND')
      .setMetallicFactor(0).setRoughnessFactor(1).setExtension('KHR_materials_unlit', unlit.createUnlit());
    const prim = doc.createPrimitive().setAttribute('POSITION', pos).setAttribute('TEXCOORD_0', uv)
      .setAttribute('NORMAL', nrm).setIndices(idx).setMaterial(mat);
    scene.addChild(doc.createNode(name).setMesh(doc.createMesh(name).addPrimitive(prim)).setTranslation([0, y, 0]));
  }

  // 6. Lane lines for the driving view: two bright blue dashed strips either side of the car (a 3.5 m lane), from
  // behind it to far ahead. Unlit and blended over the floor. The strip is cut every metre so its vertex colours can
  // fade it in and out at the ends; the dash texture repeats along it (v in dash periods) and has a texture transform,
  // which the app slides with the car's speed so the dashes flow past.
  {
    const LANE_HALF = 1.75, LINE_W = 0.26, y = 0.005;
    const verts = [], uvs = [], nrms = [], cols = [], ids = [];
    for (const cx of [-LANE_HALF, LANE_HALF]) {
      const x0 = cx - LINE_W / 2, x1 = cx + LINE_W / 2;
      const first = verts.length / 3;
      for (let z = LANE_NEAR, k = 0; z <= LANE_FAR + 1e-6; z += 1, k++) {
        verts.push(x0, y, z, x1, y, z);
        const v = (z - LANE_NEAR) / DASH_M;
        uvs.push(0, v, 1, v);
        nrms.push(0, 1, 0, 0, 1, 0);
        const a = laneFade(z);
        cols.push(1, 1, 1, a, 1, 1, 1, a);
        if (k > 0) { const p = first + (k - 1) * 2, q = p + 2; ids.push(p, q, p + 1, p + 1, q, q + 1); }
      }
    }
    const acc = (type, arr) => doc.createAccessor().setType(type).setBuffer(buffer).setArray(arr);
    const N = 64;
    const tex = doc.createTexture('lanes').setMimeType('image/png').setImage(png(N, lanePixels(N)));
    const mat = doc.createMaterial('lanes').setBaseColorTexture(tex).setAlphaMode('BLEND').setDoubleSided(true)
      .setMetallicFactor(0).setRoughnessFactor(1).setExtension('KHR_materials_unlit', unlit.createUnlit());
    mat.getBaseColorTextureInfo().setExtension('KHR_texture_transform', doc.createExtension(KHRTextureTransform).createTransform().setOffset([0, 0]));
    const prim = doc.createPrimitive().setAttribute('POSITION', acc('VEC3', new Float32Array(verts)))
      .setAttribute('TEXCOORD_0', acc('VEC2', new Float32Array(uvs))).setAttribute('NORMAL', acc('VEC3', new Float32Array(nrms)))
      .setAttribute('COLOR_0', acc('VEC4', new Float32Array(cols)))
      .setIndices(acc('SCALAR', new Uint16Array(ids))).setMaterial(mat);
    scene.addChild(doc.createNode('lanes').setMesh(doc.createMesh('lanes').addPrimitive(prim)));
  }

  // 7. Route path material for the driving view: a tiny placeholder strip named route_path, never shown. The app takes
  // its material (unlit, blended, soft-edged blue texture, vertex colours for the fade) and draws its own band with it,
  // shaped like the route ahead.
  {
    const verts = [-1.5, 0.003, 0, 1.5, 0.003, 0, 1.5, 0.003, 1, -1.5, 0.003, 1];
    const uvs = [0, 0, 1, 0, 1, 1, 0, 1];
    const nrms = [0, 1, 0, 0, 1, 0, 0, 1, 0, 0, 1, 0];
    const cols = [1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1];
    const acc = (type, arr) => doc.createAccessor().setType(type).setBuffer(buffer).setArray(arr);
    const N = 64;
    const tex = doc.createTexture('route_path').setMimeType('image/png').setImage(png(N, pathPixels(N)));
    const mat = doc.createMaterial('route_path').setBaseColorTexture(tex).setAlphaMode('BLEND').setDoubleSided(true)
      .setMetallicFactor(0).setRoughnessFactor(1).setExtension('KHR_materials_unlit', unlit.createUnlit());
    const prim = doc.createPrimitive().setAttribute('POSITION', acc('VEC3', new Float32Array(verts)))
      .setAttribute('TEXCOORD_0', acc('VEC2', new Float32Array(uvs))).setAttribute('NORMAL', acc('VEC3', new Float32Array(nrms)))
      .setAttribute('COLOR_0', acc('VEC4', new Float32Array(cols)))
      .setIndices(acc('SCALAR', new Uint16Array([0, 2, 1, 0, 3, 2]))).setMaterial(mat);
    scene.addChild(doc.createNode('route_path').setMesh(doc.createMesh('route_path').addPrimitive(prim)));
  }

}
