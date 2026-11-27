# Renders a car's catalog photo for Settings → Car → Car Models: the built car (.glb) in a raised 3/4 front view,
# white paint (the app's default), studio light, on a transparent background (the card's colour shows through,
# light or dark theme). Blender 4.2 or newer, run headless:
#   blender -b --python thumbnail.py -- <car.glb> <out.webp>
import bpy, sys, math
from mathutils import Vector

glb, out = sys.argv[sys.argv.index('--') + 1:][:2]
W, H = 640, 360

bpy.ops.wm.read_factory_settings(use_empty=True)
bpy.ops.import_scene.gltf(filepath=glb)
# Only the car: not its reflection, the floors, the lane lines or the route path strip.
for o in list(bpy.data.objects):
    if o.name.split('.')[0].startswith(('mirror', 'floor', 'lanes', 'route_path')):
        bpy.data.objects.remove(o, do_unlink=True)

# The app's default paint, metallic white.
for m in bpy.data.materials:
    if m.name == 'paint' and m.use_nodes:
        bsdf = m.node_tree.nodes.get('Principled BSDF')
        if bsdf:
            bsdf.inputs['Base Color'].default_value = (0.72, 0.72, 0.74, 1)
            bsdf.inputs['Metallic'].default_value = 0.35
            bsdf.inputs['Roughness'].default_value = 0.25

sc = bpy.context.scene
engines = [e.identifier for e in bpy.types.RenderSettings.bl_rna.properties['engine'].enum_items]
sc.render.engine = 'BLENDER_EEVEE_NEXT' if 'BLENDER_EEVEE_NEXT' in engines else 'BLENDER_EEVEE'
sc.render.resolution_x, sc.render.resolution_y = W, H
sc.render.film_transparent = True
sc.render.image_settings.file_format = 'WEBP'
sc.render.image_settings.quality = 90
sc.render.image_settings.color_mode = 'RGBA'
sc.view_settings.view_transform = 'Standard'

world = bpy.data.worlds.new('studio'); world.use_nodes = True
bg = world.node_tree.nodes['Background']; bg.inputs[0].default_value = (0.55, 0.56, 0.6, 1); bg.inputs[1].default_value = 0.45
sc.world = world

# The car's box (glTF +Z front becomes Blender -Y, up +Y becomes +Z).
pts = [o.matrix_world @ Vector(c) for o in bpy.data.objects if o.type == 'MESH' for c in o.bound_box]
lo = Vector((min(p.x for p in pts), min(p.y for p in pts), min(p.z for p in pts)))
hi = Vector((max(p.x for p in pts), max(p.y for p in pts), max(p.z for p in pts)))
mid = (lo + hi) / 2

def light(name, kind, energy, loc, size=4.0):
    l = bpy.data.lights.new(name, kind); l.energy = energy
    if kind == 'AREA': l.size = size
    o = bpy.data.objects.new(name, l); o.location = loc; sc.collection.objects.link(o)
    d = mid - Vector(loc); o.rotation_euler = d.to_track_quat('-Z', 'Y').to_euler()
light('key', 'AREA', 450, (4, -6, 5))
light('fill', 'AREA', 150, (-6, -2, 3))
light('rim', 'AREA', 300, (0, 7, 4))
light('top', 'AREA', 250, (0, 0, 7), 6)

# Raised 3/4 front view from the car's front left, the whole car filling the frame.
cam = bpy.data.objects.new('cam', bpy.data.cameras.new('cam')); sc.collection.objects.link(cam); sc.camera = cam
cam.data.lens = 50
yaw, el = math.radians(-38), math.radians(16)
direction = Vector((math.sin(yaw) * math.cos(el), -math.cos(yaw) * math.cos(el), math.sin(el)))
cam.rotation_euler = (-direction).to_track_quat('-Z', 'Y').to_euler()
cam.data.sensor_fit = 'HORIZONTAL'
# Framed on the car itself: its vertices seen from that direction, centred (lens shift) and zoomed so the car
# fills FILL of the frame's width or height, whichever is reached first.
from bpy_extras.object_utils import world_to_camera_view
FILL = 0.84
cam.location = mid + direction * 12
bpy.context.view_layer.update()
verts = [o.matrix_world @ v.co for o in bpy.data.objects if o.type == 'MESH' for v in o.data.vertices]
ndc = [world_to_camera_view(sc, cam, v) for v in verts]
x0, x1 = min(p.x for p in ndc), max(p.x for p in ndc)
y0, y1 = min(p.y for p in ndc), max(p.y for p in ndc)
k = FILL / max(x1 - x0, y1 - y0)
cam.data.lens *= k
# Shift is in units of the frame's width: move the car's middle to the frame's middle.
cam.data.shift_x = ((x0 + x1) / 2 - 0.5) * k
cam.data.shift_y = ((y0 + y1) / 2 - 0.5) * k * H / W

sc.render.filepath = out
bpy.ops.render.render(write_still=True)
