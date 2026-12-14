"""Audit the non-textured shape away from the six calibrated cameras."""
import bpy as b, math
from mathutils import Vector
from pathlib import Path
base=Path(__file__).resolve().parent
s=b.context.scene
s.timeline_markers.clear()
s.render.engine='BLENDER_WORKBENCH'
s.render.resolution_x=s.render.resolution_y=480
s.render.film_transparent=False
sh=s.display.shading
sh.color_type='OBJECT'
sh.show_cavity=True
sh.cavity_type='BOTH'
sh.show_shadows=True
sh.light='STUDIO'
s.display.render_aa='16'
s.camera.data.ortho_scale=49
for i,yaw in enumerate([-25,22,157]):
    v=Vector((math.sin(math.radians(yaw)),-math.cos(math.radians(yaw)),.39))
    s.camera.location=v*70+Vector((0,-2,-13))
    s.camera.rotation_euler=(-v).to_track_quat('-Z','Y').to_euler()
    s.render.filepath=str(base/('solid'+str(i)+'.png'))
    b.ops.render.render(write_still=True)
