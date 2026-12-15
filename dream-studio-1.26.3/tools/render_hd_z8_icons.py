"""Render centered assembly previews and flat inventory sprites from game meshes."""

from pathlib import Path
import json
from shutil import copyfile
import sys
from tempfile import TemporaryDirectory

import bpy
from mathutils import Vector
import numpy as np

sys.path.insert(0,str(Path(__file__).resolve().parent))
from render_hd_lens_icons import item_geometry

sys.path.insert(0,str(Path(__file__).resolve().parent/"modeling"))
from make_hd_z8_items import with_portrait


def studio():
    bpy.ops.object.select_all(action="SELECT")
    bpy.ops.object.delete(use_global=False)
    scene = bpy.context.scene
    scene.render.engine = "CYCLES"
    scene.cycles.samples = 20
    scene.cycles.use_denoising = True
    scene.cycles.transparent_max_bounces = 24
    scene.render.resolution_x, scene.render.resolution_y = 640,352
    scene.render.resolution_percentage = 100
    scene.render.film_transparent = True
    scene.render.image_settings.file_format = "PNG"
    scene.render.image_settings.color_mode = "RGBA"
    scene.view_settings.view_transform = "Standard"
    scene.world.use_nodes = True
    background = next(n for n in scene.world.node_tree.nodes if n.type == "BACKGROUND")
    background.inputs["Color"].default_value = (.77,.80,.84,1)
    background.inputs["Strength"].default_value = .43
    cam = bpy.data.objects.new("Inventory camera",bpy.data.cameras.new("Inventory camera"))
    bpy.context.collection.objects.link(cam)
    scene.camera = cam
    cam.data.type = "ORTHO"
    view = Vector((-.79,.58,.34)).normalized()
    facing = (-view).to_track_quat("-Z","Y")
    cam.rotation_euler = facing.to_euler()
    right,up = facing@Vector((1,0,0)),facing@Vector((0,1,0))
    lamps = []
    for name, vector, color, power, size in (
            ("Key",(-.8,1,1.7),(1,.98,.95),29,1.1),
            ("Fill",(-1,-1,.45),(.94,.97,1),12,.97),
            ("Rim",(.75,-.55,1.15),(1,1,1),9,.85)):
        data = bpy.data.lights.new(name,"AREA")
        data.color,data.shape = color,"DISK"
        obj = bpy.data.objects.new(name,data)
        bpy.context.collection.objects.link(obj)
        lamps.append((obj,Vector(vector).normalized(),power,size))

    def frame(objects, output):
        axes = np.asarray((right,up,view))
        projections = []
        for obj in objects:
            vertices = np.empty(len(obj.data.vertices)*3,dtype=np.float32)
            obj.data.vertices.foreach_get("co",vertices)
            projections.append(vertices.reshape(-1,3) @ axes.T)
        lower = np.min([p.min(axis=0) for p in projections],axis=0)
        upper = np.max([p.max(axis=0) for p in projections],axis=0)
        center = Vector(((lower+upper)*.5) @ axes)
        width,height = (upper-lower)[:2]
        size = max(width,height*640/352)
        cam.location = center+view*(size+5)
        cam.data.ortho_scale = size*1.11
        distance = 3*size
        for obj,direction,power,diameter in lamps:
            obj.location = center+direction*distance
            obj.rotation_euler = (-direction).to_track_quat("-Z","Y").to_euler()
            # Match irradiance and apparent softbox size across short bodies and long lenses.
            obj.data.energy = power*distance**2
            obj.data.size = diameter*distance
        scene.render.filepath = str(output)
        bpy.ops.render.render(write_still=True)

    return frame


def sprite_from(preview, output):
    thumb = bpy.data.images.load(str(preview))
    pixels = np.empty(640*352*4,dtype=np.float32)
    thumb.pixels.foreach_get(pixels)
    pixels = pixels.reshape(352,640,4)
    ys,xs = np.where(pixels[:,:,3] > .02)
    crop = pixels[ys.min():ys.max()+1,xs.min():xs.max()+1]
    h,w = crop.shape[:2]
    side = int(np.ceil(max(h,w)*1.11))
    square = np.zeros((side,side,4),dtype=np.float32)
    y,x = (side-h)//2,(side-w)//2
    square[y:y+h,x:x+w] = crop
    sprite = bpy.data.images.new("Inventory sprite",width=side,height=side,alpha=True)
    sprite.pixels.foreach_set(square.ravel())
    sprite.scale(192,192)
    sprite.filepath_raw = str(output)
    sprite.file_format = "PNG"
    sprite.save()
    bpy.data.images.remove(sprite)
    bpy.data.images.remove(thumb)


def remove(objects):
    for obj in objects:
        geometry = obj.data
        bpy.data.objects.remove(obj,do_unlink=True)
        bpy.data.meshes.remove(geometry)


def assembly_previews(item, icon):
    from import_blockbench_lenses import VARIANTS

    paths = {
        "nikon_z8": "body",
        "nikon_z8_z14_24": "14_24",
        "nikon_z8_z24_120_24": "24_120",
        "nikon_z8_z58_noct": "58_noct",
        "nikon_z8_z100_400_100": "100_400",
        "nikon_z8_z600_600": "600",
        "nikon_z8_z14_24_hd": "hd_14",
        "nikon_z8_z24_120_hd": "hd_24",
        "nikon_z8_z100_400_hd": "hd_100",
        "nikon_z8_z600_hd": "hd_600",
        "hasselblad_x2d_ii": "x2d_ii",
        "hasselblad_x2d_ii_xcd35_100": "xcd35_100",
    }
    names = [paths[item]] if item in paths else []
    names += [f"imported_{variant.focal}" for variant in VARIANTS if item == variant.mounted]
    if icon.startswith("z8_hd_icon"):
        names.append(icon.replace("z8_hd_icon","z8_hd",1))
    return names


def render(assets, selected):
    aliases = {"assembly_z8": "nikon_z8", "assembly_z8_mounted": "nikon_z8_z24_120_24"}
    frame = studio()
    jobs = {}
    portraits = {}
    for path in sorted((assets/"items").glob("*.json")):
        name = path.stem
        if not name.startswith(("nikon_","nikkor_","hasselblad_")) or (selected and name not in selected):
            continue
        definition = json.loads(path.read_bytes())["model"]
        fallback = definition
        icon = "lens_icon_"+name
        if definition["type"] == "minecraft:select":
            fallback = definition["fallback"]
            gui = next(case["model"] for case in definition["cases"] if case["when"] == "gui")
            icon = gui["model"].split("/")[-1]
            if icon in jobs and jobs[icon][0] != fallback:
                icon = "lens_icon_"+name
                with_portrait(name,fallback,icon,prefix="",assets=assets)
        else:
            with_portrait(name,fallback,icon,prefix="",assets=assets)
        portraits[name] = icon
        jobs.setdefault(icon,(fallback,set()))[1].update(assembly_previews(name,icon))

    with TemporaryDirectory() as temp:
        draft = Path(temp)/"portrait.png"
        for icon,(model,previews) in jobs.items():
            objects = item_geometry(assets,model)
            frame(objects,draft)
            sprite_from(draft,assets/"textures/item"/f"{icon}.png")
            for preview in previews:
                copyfile(draft,assets/"textures/gui"/f"assembly_preview_{preview}.png")
            remove(objects)
            print("Rendered",icon,flush=True)

    for alias,target in aliases.items():
        if target in portraits:
            definition = json.loads((assets/"items"/f"{alias}.json").read_bytes())["model"]
            fallback = definition.get("fallback",definition)
            with_portrait(alias,fallback,portraits[target],prefix="",assets=assets)


if __name__ == "__main__":
    path,*selected = sys.argv[sys.argv.index("--")+1:]
    if selected == ["imported"]:
        from import_blockbench_lenses import VARIANTS

        selected = [name for variant in VARIANTS for name in (
            variant.standalone,variant.mounted,"nikon_z8_hd"+variant.mounted.removeprefix("nikon_z8"))]
    render(Path(path),set(selected))
