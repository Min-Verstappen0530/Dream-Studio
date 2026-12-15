"""Export the full-resolution Nikon Z8 Blender material model into the DSL3 item format."""

from pathlib import Path
import struct
import sys

import bpy
import numpy as np


ATLAS_SIZE = 1024
GLASS_SIZE = 64
# Lens-space origin: on the front flat face of the metal flange, centered on the FX sensor.
FLANGE = (14.7189, -24.4194, 47.295)
SKIN = "机身 · 散射蒙皮"
SENSOR = "FX CMOS · 入射角干涉色"
GLAZING = {
    "FX 盖玻璃 · 薄层反射": ((86, 139, 130), 29),
    "Z8 新建 · 目镜 · 增透光学玻璃": ((178, 151, 114), 34),
    "肩屏 · 抗反射透明保护玻璃": ((190, 200, 218), 29),
}


def srgb(linear):
    return np.clip(np.where(linear < .00313, 12.92 * linear, 1.055 * linear ** (1/2.4) - .055), 0, 1)


def base_color(material):
    if material is None or not material.use_nodes:
        return (.025, .027, .030)
    nodes = material.node_tree.nodes
    bsdf = next(n for n in nodes if n.type == "BSDF_PRINCIPLED")
    color = bsdf.inputs["Base Color"]
    if color.is_linked and color.links[0].from_node.type == "VALTORGB":
        return color.links[0].from_node.color_ramp.evaluate(.5)[:3]
    return color.default_value[:3]


def image(name, atlas, folder, alpha):
    texture = bpy.data.images.new(name, width=atlas.shape[1], height=atlas.shape[0], alpha=alpha)
    texture.colorspace_settings.name = "sRGB"
    texture.pixels.foreach_set(np.ascontiguousarray(atlas, dtype=np.float32).ravel())
    texture.filepath_raw = str(folder / (name + ".png"))
    texture.file_format = "PNG"
    texture.save()


def export(assets):
    scene = bpy.context.scene
    scene.frame_set(1)  # Open protection shutter, exposing the sensor in the body-only item.
    depsgraph = bpy.context.evaluated_depsgraph_get()
    atlas = np.ones((ATLAS_SIZE, ATLAS_SIZE, 4), dtype=np.float32)
    atlas[:, :, :3] = srgb(np.array((.025, .027, .030)))
    glass = np.zeros((GLASS_SIZE, GLASS_SIZE, 4), dtype=np.float32)
    swatches = {}
    for index, (name, (rgb, alpha)) in enumerate(GLAZING.items()):
        x = 34 + index*9
        glass[33:60, x:x+8] = (*rgb, alpha)
        swatches[name] = ((x+4)/GLASS_SIZE, 46/GLASS_SIZE)
    glass /= 255

    relief = bpy.data.images["蒙皮压纹.png"]
    w, h = relief.size
    pixels = np.empty(w*h*4, dtype=np.float32)
    relief.pixels.foreach_get(pixels)
    gray = pixels.reshape(h, w, 4)[:, :, 0]
    relief = gray[np.linspace(0,h*8,300,endpoint=False,dtype=int)%h][:,np.linspace(0,w*8,300,endpoint=False,dtype=int)%w]
    skin = np.asarray(base_color(bpy.data.materials[SKIN]))
    tile = srgb(skin * (.72+.46*relief[:, :, None]))
    for i in range(3):
        atlas[64:364, i*320+10:i*320+310, :3] = tile

    ramp = next(n.color_ramp for n in bpy.data.materials[SENSOR].node_tree.nodes if n.type == "VALTORGB")
    v, u = np.mgrid[0:144, 0:232] / np.array([[[143]], [[231]]])
    profile = np.clip(.25+.46*u-.19*v, 0, 1)
    spectrum = np.array([ramp.evaluate(float(i))[:3] for i in np.linspace(0,1,256)])
    atlas[404:548, 16:248, :3] = srgb(spectrum[np.rint(profile*255).astype(int)])

    opaque, translucent = bytearray(), bytearray()
    corner = struct.Struct(">3f2H")
    palette = {}
    source_faces = 0
    for obj in scene.objects:
        if obj.hide_render or obj.type not in {"MESH", "CURVE", "FONT"}:
            continue
        evaluated = obj.evaluated_get(depsgraph)
        mesh = evaluated.to_mesh()
        try:
            source_faces += len(mesh.polygons)
            world = [evaluated.matrix_world @ vertex.co for vertex in mesh.vertices]
            points = [(y-FLANGE[1], FLANGE[0]-x, z-FLANGE[2]) for x,y,z in world]
            slots = [s.material for s in evaluated.material_slots]
            triangles = {}
            if any(p.loop_total > 4 for p in mesh.polygons):
                for triangle in mesh.loop_triangles:
                    if mesh.polygons[triangle.polygon_index].loop_total > 4:
                        triangles.setdefault(triangle.polygon_index, []).append(tuple(triangle.vertices))
            normal_matrix = evaluated.matrix_world.to_3x3().inverted().transposed()
            reverse = evaluated.matrix_world.to_3x3().determinant() < 0
            for p in mesh.polygons:
                mat = slots[p.material_index] if p.material_index < len(slots) else None
                name = mat.name if mat else ""
                texel = swatches.get(name)
                output = translucent if texel else opaque
                skin_axis = None
                if name == SKIN:
                    normal = normal_matrix @ p.normal
                    skin_axis = max(range(3), key=lambda i: abs(normal[i]))
                elif name != SENSOR and not texel:
                    if name not in palette:
                        i = len(palette)
                        x, y = i % 64 * 16, i // 64 * 16
                        if y >= 64:
                            raise ValueError("Z8 material palette overlaps the textured regions")
                        atlas[y:y+16,x:x+16,:3] = srgb(np.array(base_color(mat)))
                        palette[name] = ((x+8)/ATLAS_SIZE,(y+8)/ATLAS_SIZE)
                    texel = palette[name]
                polygons = triangles.get(p.index) if p.loop_total > 4 else (tuple(p.vertices),)
                for order in polygons:
                    if reverse:
                        order = order[::-1]
                    if len(order) == 3:
                        order += (order[-1],)
                    for i in order:
                        x,y,z = world[i]
                        uv = texel
                        if skin_axis is not None:
                            u,v = ((y,z),(x,z),(x,y))[skin_axis]
                            uv = ((12+skin_axis*320+296*(u+84)/168)/ATLAS_SIZE,
                                  (66+296*(v+84)/208)/ATLAS_SIZE)
                        elif name == SENSOR:
                            uv = ((18+228*(x-14.7189+17.95)/35.9)/ATLAS_SIZE,
                                  (406+140*(z-47.295+11.95)/23.9)/ATLAS_SIZE)
                        output.extend(corner.pack(*points[i],*(int(round(value*65535)) for value in uv)))
        finally:
            evaluated.to_mesh_clear()

    mesh_path = assets / "models/mesh/z8_hd.bin"
    with mesh_path.open("wb") as stream:
        counts = [len(data)//64 for data in (opaque, translucent)]
        stream.write(struct.pack(">4s6I", b"DSL3", counts[0], 0, 0, counts[1], 0, 0))
        stream.write(opaque)
        stream.write(translucent)
    image("z8_hd", atlas, assets/"textures/item", False)
    image("z8_hd_glass", glass, assets/"textures/item", True)
    print("Z8 HD source faces:", source_faces, "game faces:", counts)


if __name__ == "__main__":
    export(Path(sys.argv[sys.argv.index("--")+1]))
