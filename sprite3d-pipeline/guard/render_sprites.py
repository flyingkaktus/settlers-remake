"""Blender background script. Renders two sets from the original Aurelius.blend."""
import bpy
import math
from mathutils import Vector
from pathlib import Path

HERE = Path(__file__).resolve().parent
scene = bpy.context.scene
objects = scene.objects
root = objects["Aurelius"]
camera = scene.camera
pitch = math.asin(9 / (16 * math.sqrt(.75)))
target = Vector((0, 0, 1.0))
camera.location = target + Vector((0, -8*math.cos(pitch), 8*math.sin(pitch)))
camera.rotation_euler = (target - camera.location).to_track_quat('-Z', 'Y').to_euler()
scene.render.film_transparent = True
scene.render.image_settings.color_mode = 'RGBA'
scene.render.resolution_x = scene.render.resolution_y = 64 * 6
scene.cycles.samples = 8
scene.cycles.seed = 7
bpy.context.preferences.filepaths.save_version = 0

def render(name, scale):
    camera.data.ortho_scale = scale * 64 / 48
    for i, direction in enumerate(('south_east', 'east', 'north_east', 'north_west', 'west', 'south_west')):
        root.rotation_euler.z = math.radians(30 + i * 60)
        scene.render.filepath = str(HERE / 'renders' / name / (direction + '.png'))
        bpy.ops.render.render(write_still=True)

def material(name, rgb, metallic=0, rough=.55):
    m = bpy.data.materials[name]
    c = tuple((v/255)**2.2 for v in rgb) + (1,)
    m.diffuse_color = c
    inputs = m.node_tree.nodes.get('Principled BSDF').inputs
    inputs['Base Color'].default_value = c
    inputs['Metallic'].default_value = metallic
    inputs['Roughness'].default_value = rough

def field_guard():
    # Keep the sun insignia and simplify small details that shimmer at 33 px.
    for o in list(objects):
        part = o.name.split('.')[0]
        if part in {'Helmbusch', 'Stirnmedaillon', 'Niete', 'Niet', 'Schurz', 'Kinnbart',
                    'Schnurrbart', 'Grat', 'Lichtpunkt', 'Riemen', 'Beschlag'}:
            bpy.data.objects.remove(o, do_unlink=True)
        elif part in {'Helm', 'Helmrand', 'Schirm', 'Panzer', 'Schulter', 'Borte'}:
            o.data.materials[0] = bpy.data.materials['Stahl']
        elif part == 'Strahl':
            if int(o.name.partition('.')[2] or 0) % 2:
                bpy.data.objects.remove(o, do_unlink=True)
        elif part == 'Nase':
            o.scale *= 1.23
        elif part == 'Saum':
            o.data.materials[0] = bpy.data.materials['Karmin']
    objects['Kopf'].scale = (.76, .76, .84)
    objects['Kopf'].location.z = 1.44
    objects['Sonnenschild'].scale = (.88, .88, .88)
    objects['Sonnenschild'].location = (.42,-.44,.95)
    objects['Sonnenschild'].rotation_euler.z = .78
    objects['Kurzschwert'].rotation_euler = (1.54,-.03,-.015)
    objects['Kurzschwert'].scale.z = 1.19
    for sign in (-1, 1):
        leg = objects['Bein '+str(sign)]
        leg.location = (.183*sign, -.055*sign, 0)
        leg.rotation_euler.z = .20*sign
    material('Stahl', (153,161,167), .35, .37)
    material('Messing', (158,118,61), .28)
    material('Spielerfarbe', (183,30,17))
    material('Haut', (210,139,84))
    material('Leinen', (222,184,113))
    scene.world.color = (.30,.33,.41)
    for o in objects:
        if o.type == 'LIGHT':
            o.data.energy = 0
    bpy.ops.object.light_add(type='SUN', location=(-5,-3,4))
    sun = bpy.context.object
    sun.rotation_euler = (-sun.location).to_track_quat('-Z','Y').to_euler()
    sun.data.energy = 4.1
    sun.data.angle = .15
    scene.view_settings.view_transform = 'Standard'
    scene.view_settings.look = 'None'

import sys
if '--variant-only' not in sys.argv:
    render('studio', 2.92)
field_guard()
render('field', 2.46)
root.rotation_euler.z = math.radians(-30)
scene.render.filepath = '//field.png'
bpy.ops.wm.save_as_mainfile(filepath=str(HERE/'Feldwache.blend'))
