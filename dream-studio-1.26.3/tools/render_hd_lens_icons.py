"""Load the game geometry and materials used by item thumbnail renders."""

import json
import struct

import bpy
from mathutils import Quaternion, Vector
import numpy as np


def textured(path, glass=False):
    mat = bpy.data.materials.new(path.stem)
    mat.use_nodes = True
    nodes, links = mat.node_tree.nodes, mat.node_tree.links
    image = nodes.new("ShaderNodeTexImage")
    image.image = bpy.data.images.load(str(path),check_existing=True)
    bsdf = next(node for node in nodes if node.type == "BSDF_PRINCIPLED")
    bsdf.inputs["Roughness"].default_value = .34 if glass else .67
    bsdf.inputs["Specular IOR Level"].default_value = .26 if glass else .13
    links.new(image.outputs["Color"],bsdf.inputs["Base Color"])
    if glass:
        links.new(image.outputs["Alpha"],bsdf.inputs["Alpha"])
    return mat


def object_from_faces(name, coords, uv, material):
    count = len(coords)
    mesh = bpy.data.meshes.new(name)
    mesh.vertices.add(4*count)
    mesh.vertices.foreach_set("co",coords.ravel())
    mesh.loops.add(4*count)
    mesh.loops.foreach_set("vertex_index",np.arange(4*count,dtype=np.int32))
    mesh.polygons.add(count)
    mesh.polygons.foreach_set("loop_start",np.arange(0,4*count,4,dtype=np.int32))
    mesh.polygons.foreach_set("loop_total",np.full(count,4,dtype=np.int32))
    mesh.uv_layers.new().uv.foreach_set("vector",uv.ravel())
    mesh.materials.append(material)
    mesh.update()
    obj = bpy.data.objects.new(name,mesh)
    bpy.context.collection.objects.link(obj)
    return obj


def binary_item(assets, stem, converter=False):
    with (assets/"models/mesh"/f"{stem}.bin").open("rb") as source:
        magic,*counts = struct.unpack(">4s6I",source.read(28))
        assert magic == b"DSL3"
        dtype = [("coord",">f4",(3,)),("uv",">u2",(2,))]
        geometry = np.fromfile(source,dtype=dtype)
    offsets = np.r_[0,np.cumsum(counts)]*4
    objects = []
    for layer in (0,3):
        fixed = geometry[offsets[layer]:offsets[layer+1]]
        selector = layer+2 if converter else layer+1
        moving = geometry[offsets[selector]:offsets[selector+1]]
        corners = np.concatenate((fixed,moving))
        if not len(corners):
            continue
        coords = corners["coord"].astype(np.float32).reshape(-1,4,3)*.01
        uv = corners["uv"].astype(np.float32).reshape(-1,4,2)/65535
        material = textured(assets/"textures/item"/(stem+("_glass" if layer else "")+".png"),bool(layer))
        objects.append(object_from_faces(stem+str(layer),coords,uv,material))
    return objects


def read_model(assets, name):
    child = json.loads((assets/"models/item"/f"{name}.json").read_text(encoding="utf-8"))
    parent_name = child.get("parent","")
    if not parent_name.startswith("physical_camera:item/"):
        return child
    parent = read_model(assets,parent_name.split("/")[-1])
    return {**parent,**child,
            "textures": {**parent.get("textures",{}),**child.get("textures",{})},
            "display": {**parent.get("display",{}),**child.get("display",{})}}


def cuboid_item(assets, model):
    corners = {
        "north": ((1,0,0),(0,0,0),(0,1,0),(1,1,0)),
        "south": ((0,0,1),(1,0,1),(1,1,1),(0,1,1)),
        "west": ((0,0,0),(0,0,1),(0,1,1),(0,1,0)),
        "east": ((1,0,1),(1,0,0),(1,1,0),(1,1,1)),
        "up": ((0,1,1),(1,1,1),(1,1,0),(0,1,0)),
        "down": ((0,0,0),(1,0,0),(1,0,1),(0,0,1)),
    }
    parts = {}
    axes = {"x":Vector((1,0,0)),"y":Vector((0,1,0)),"z":Vector((0,0,1))}
    scale = model.get("display",{}).get("firstperson_righthand",{}).get("scale",[1])[0]
    center = Vector((8,8,8))
    for element in model.get("elements",[]):
        lo,hi = element["from"],element["to"]
        rotation = element.get("rotation")
        for side,face in element["faces"].items():
            coords, uv = parts.setdefault(face["texture"][1:],([],[]))
            positions = [Vector([hi[i] if point[i] else lo[i] for i in range(3)]) for point in corners[side]]
            if rotation:
                origin = Vector(rotation["origin"])
                turn = Quaternion(axes[rotation["axis"]],np.radians(rotation["angle"]))
                positions = [origin+turn@(p-origin) for p in positions]
            if scale != 1:
                positions = [center+(p-center)*scale for p in positions]
            coords.append([((p.z-5.50)*.1,(p.x-6.47)*.1,(p.y-6.69)*.1) for p in positions])
            u0,v0,u1,v1 = face.get("uv",[0,0,16,16])
            uv_face = [(u0,16-v1),(u1,16-v1),(u1,16-v0),(u0,16-v0)]
            shift = (face.get("rotation",0)//90)%4
            uv.append(uv_face[shift:]+uv_face[:shift])
    body = []
    for slot,(coords,uv) in parts.items():
        name = model["textures"][slot].split(":")[1]
        body.append(object_from_faces(slot,np.asarray(coords,dtype=np.float32),
                    np.asarray(uv,dtype=np.float32)/16,textured(assets/"textures"/(name+".png"),slot == "glass")))
    return body


def item_geometry(assets, model):
    if model["type"] == "minecraft:composite":
        return [obj for part in model["models"] for obj in item_geometry(assets,part)]
    definition = read_model(assets,model["model"].split("/")[-1])
    objects = cuboid_item(assets,definition)
    textures = definition.get("textures",{})
    if "dream_studio_hd_lens" in textures:
        stem = textures["dream_studio_hd_lens"].split("/")[-1]
        objects.extend(binary_item(assets,stem,"dream_studio_hd_tc" in textures))
    return objects


if __name__ == "__main__":
    from pathlib import Path
    import sys
    from tempfile import TemporaryDirectory

    sys.path.insert(0,str(Path(__file__).resolve().parent))
    from render_hd_z8_icons import sprite_from, studio

    asset_dir, body_dir, focal = sys.argv[sys.argv.index("--")+1:]
    assets = Path(asset_dir)
    look = Path(body_dir)
    frame = studio()
    optics = binary_item(assets,f"z{focal}_hd")
    body = cuboid_item(look,read_model(look,"nikon_z8"))
    with TemporaryDirectory() as temp:
        for mounted in (False,True):
            for obj in body:
                obj.hide_render = not mounted
            draft = assets/"textures/gui"/f"assembly_preview_hd_{focal}.png" if mounted else Path(temp)/"standalone.png"
            draft.parent.mkdir(parents=True,exist_ok=True)
            frame(optics+body if mounted else optics,draft)
            suffix = "_mounted" if mounted else ""
            sprite_from(draft,assets/"textures/item"/f"z{focal}_hd_icon{suffix}.png")
