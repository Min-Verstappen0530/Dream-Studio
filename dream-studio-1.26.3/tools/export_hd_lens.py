"""Run with Blender -b <source.blend> -P export_hd_lens.py -- <14|24|100|600> <assets/physical_camera>.

R02/R05 are in millimetres, with the mating flange at X=0 and the front at -X.
The mechanical assembly and optical surfaces are exported into separate item render passes.
"""

import math
from pathlib import Path
import struct
import sys

import bpy
from mathutils import Vector
from mathutils import Matrix
from mathutils.bvhtree import BVHTree
import numpy as np


WIDTH, HEIGHT, GUTTER = 4096, 4096, 8
ATLAS = np.zeros((HEIGHT, WIDTH, 4), dtype=np.uint8)
ATLAS[:, :, 3] = 255
GLASS_SIZE = 512
GLASS_ATLAS = np.zeros((GLASS_SIZE, GLASS_SIZE, 4), dtype=np.uint8)
NEXT_Y = 16
PALETTE = {}
RNG = np.random.default_rng(20)
MASKS = {}
NEXT_X = 2048

WHITE_MODEL = {
    "白模 · 内衬与缝隙": (15, 16, 18),
    "白模 · 包边": (30, 31, 34),
    "白模 · 字标定位": (211, 210, 202),
    "白模 · 按键": (35, 36, 39),
    "白模 · 握持胶": (28, 29, 30),
    "白模 · 金属装配面": (150, 151, 151),
    "白模 · 镜筒": (43, 44, 47),
}


def material_value(mat):
    if mat and mat.name in WHITE_MODEL:
        return np.array(WHITE_MODEL[mat.name])
    if not mat or not mat.node_tree:
        return np.array([28, 29, 32])
    if ("enamel" in mat.name.lower() and " · " not in mat.name or "pearl" in mat.name
            or "white alignment" in mat.name):
        return np.array([206, 208, 205])
    node = next((n for n in mat.node_tree.nodes if n.type == "BSDF_PRINCIPLED"),None)
    if node is None:
        return np.array([37,38,42])
    linear = np.array(node.inputs["Base Color"].default_value[:3])
    rgb = np.where(linear < .00313, 12.92 * linear, 1.055 * linear ** (1 / 2.4) - .055)
    return np.clip((8 + 245 * rgb) * (1 - .27 * node.inputs["Metallic"].default_value), 0, 255)


def flat_uv(mat):
    if mat not in PALETTE:
        index = len(PALETTE)
        if (index + 1) * 16 > WIDTH:
            raise ValueError("Material palette exceeds atlas width")
        PALETTE[mat] = index
        ATLAS[:16, index * 16:index * 16 + 16, :3] = material_value(mat)
    return 16 * PALETTE[mat] + 8, 8


class Chart:
    def __init__(self, kind, w, h, lo, hi, origin=None, atlas=GLASS_ATLAS):
        global NEXT_Y
        self.kind, self.w, self.h, self.lo, self.hi = kind, w, h, lo, hi
        if origin is None:
            self.x, self.y, self.atlas = GUTTER, NEXT_Y + GUTTER, ATLAS
            NEXT_Y += h + 2 * GUTTER
        else:
            self.x, self.y = origin
            self.atlas = atlas
        if self.y + h + GUTTER > self.atlas.shape[0] or self.x + w + GUTTER > self.atlas.shape[1]:
            raise ValueError("Lens atlas overflow")

    def uv(self, vertices):
        if self.kind == "radial":
            ys = [(v.x - self.lo) / (self.hi - self.lo) for v in vertices]
            xs = [(math.atan2(v.y, v.z) / math.tau) % 1 for v in vertices]
            if max(xs) - min(xs) > .5:
                xs = [s + 1 if s < .5 else s for s in xs]
        else:
            xs = [(.5 + .5 * v.y / self.hi) for v in vertices]
            ys = [(.5 + .5 * v.z / self.hi) for v in vertices]
        return [(self.x + u * self.w, self.y + v * self.h) for u, v in zip(xs, ys)]

    def polygons(self, vertices):
        polygon = list(zip(vertices, self.uv(vertices)))
        seam = self.x + self.w
        if self.kind != "radial" or max(uv[0] for _, uv in polygon) <= seam:
            return [polygon]
        # Split triangles crossing the wrap so atlas sampling stays in the assigned tile.
        parts = []
        for before in (True, False):
            clipped = []
            for (a, (u, v)), (b, (s, t)) in zip(polygon, polygon[1:] + polygon[:1]):
                low, next_low = u <= seam, s <= seam
                if low == before:
                    clipped.append((a, (u if before else u - self.w, v)))
                if low != next_low:
                    mix = (seam - u) / (s - u)
                    clipped.append((a.lerp(b, mix), (seam if before else self.x, v + mix * (t - v))))
            if len(clipped) >= 3:
                parts.append(clipped)
        return parts

    def write(self, colors):
        mode = "wrap" if self.kind == "radial" else "edge"
        colors = np.pad(colors, ((0, 0), (GUTTER, GUTTER), (0, 0)), mode=mode)
        colors = np.pad(colors, ((GUTTER, GUTTER), (0, 0), (0, 0)), mode="edge")
        self.atlas[self.y-GUTTER:self.y+self.h+GUTTER,self.x-GUTTER:self.x+self.w+GUTTER,:colors.shape[2]] = colors

    def texel(self, u, v):
        return self.x+self.w*min(1,max(0,u)), self.y+self.h*min(1,max(0,v))


def baked_surface(mesh, chart):
    coords = [v.co for v in mesh.vertices]
    tree = BVHTree.FromPolygons(coords, [p.vertices[:] for p in mesh.polygons])
    colors = [material_value(mat) for mat in mesh.materials]
    rgb = np.full((chart.h, chart.w, 3), (33, 35, 38), dtype=float)
    if chart.kind == "radial":
        angles = (np.arange(chart.w) + .5) * math.tau / chart.w
        rays = [Vector((0, math.sin(a), math.cos(a))) for a in angles]
        origins = [r * 55 for r in rays]
        x0, x1 = chart.lo, chart.hi
    for j in range(chart.h):
        v = (j + .5) / chart.h
        for i in range(chart.w):
            u = (i + .5) / chart.w
            if chart.kind == "radial":
                ray = rays[i]
                origin = origins[i].copy()
                origin.x = x0 + v * (x1 - x0)
                march = -ray
            else:
                origin = Vector((chart.lo, (2 * u - 1) * chart.hi, (2 * v - 1) * chart.hi))
                march = Vector((1, 0, 0))
                ray = -march
            hit, normal, index, _ = tree.ray_cast(origin, march)
            if hit is None:
                continue
            face = mesh.polygons[index]
            color = colors[face.material_index]
            # A local grazing-light term transfers the original flutes and engraving into color.
            tangent = Vector((.34, -ray.z, ray.y)).normalized()
            radial = max(0, normal.dot(ray))
            shade = .76 + .24 * radial + .24 * normal.dot(tangent)
            if color.mean() > 150:
                shade = .80 + .20 * radial
            rgb[j, i] = color * shade
    noise = RNG.normal(0, .85, size=(chart.h, chart.w, 1))
    chart.write(np.clip(rgb + noise, 0, 255).astype(np.uint8))


def plaque_backing(chart, mesh):
    image = bpy.data.images["badge.png"]
    pixels = np.empty(len(image.pixels), dtype=np.float32)
    image.pixels.foreach_get(pixels)
    width,height = image.size
    xs = ((np.arange(chart.w)+.5)*width/chart.w).astype(int)
    ys = ((np.arange(chart.h)+.5)*height/chart.h).astype(int)
    # The Blender shader reads luminance from this opaque grayscale artwork.
    mask = pixels.reshape(height,width,4)[ys[:,None],xs,0,None]
    chart.write((np.array([48,49,51])+mask*[151,157,161]).astype(np.uint8))
    layer = mesh.uv_layers["Badge local"].data
    return {loop.vertex_index:chart.texel(*coord.uv) for loop,coord in zip(mesh.loops,layer)}


def plaque_glass(chart, points):
    u,v = np.meshgrid((np.arange(chart.w)+.5)/chart.w,(np.arange(chart.h)+.5)/chart.h)
    # A soft reflection gives the clear face depth. The brighter glints follow
    # the bevel and leave the under-glass silver artwork legible.
    lower = np.exp(-((v-.11)/.08)**2) * np.exp(-((u-.50)/.46)**4)
    rim = np.exp(-((u-.95)/.021)**2) * np.exp(-((v-.61)/.43)**4)
    corner = np.exp(-(((u-.865)/.22)**2+((v-.925)/.045)**2))
    sweep = np.exp(-((v-.79+.37*(u-.60))/.22)**2) * np.exp(-((u-.53)/.65)**2)
    gloss = np.minimum(1,.70*lower+.69*rim+.80*corner+.25*sweep)
    rgb = np.array([37,43,49])+gloss[:,:,None]*[192,194,192]
    alpha = np.minimum(148,29+135*gloss)
    chart.write(np.dstack((rgb,alpha)).astype(np.uint8))

    x0,x1 = min(p.x for p in points),max(p.x for p in points)
    angle = lambda p: math.atan2(-p.y,p.z)
    t0,t1 = min(map(angle,points)),max(map(angle,points))
    return [chart.texel((p.x-x0)/(x1-x0),(t1-angle(p))/(t1-t0)) for p in points]


def coating(chart, wide, outside):
    a = (np.arange(chart.w) + .5) / (chart.w * .5) - 1
    x, y = np.meshgrid(a, a)
    r = np.sqrt(x*x + y*y)
    edge = np.exp(-((r - .85) / .13)**2)
    diagonal = np.exp(-((x + .55*y + .31) / .16)**2) * np.exp(-((y - .27) / .59)**2)
    blue = np.exp(-(((x - .36) / .54)**2 + ((y - .63) / .21)**2))
    hot = np.exp(-(((x + .51) / .22)**2 + ((y - .40) / .23)**2))
    rgb = (np.array([30, 39, 46]) + edge[:, :, None] * [31, 36, 33]
           + diagonal[:, :, None] * ([24, 85, 82] if wide else [61, 83, 38])
           + blue[:, :, None] * [25, 43, 81] + hot[:, :, None] * [112, 105, 90])
    # The strongest reflections come from the exposed glass. Weak internal
    # reflections leave a clear line of sight through the assembled lens.
    alpha = (32 + 48*edge + 47*diagonal + 24*blue + 40*hot if outside
             else 2 + 6*edge + 4*diagonal + 2*blue)
    chart.write(np.dstack((rgb,alpha)).astype(np.uint8))


def source_objects(kind):
    for obj in bpy.context.scene.objects:
        if obj.type not in {"MESH", "FONT", "CURVE"} or obj.hide_render or not obj.users_collection:
            continue
        group = obj.users_collection[0].name.split()[0]
        groups = {"01","02","03","04","05"} if kind in (14,24) else {"01","02","03","04","04b","05","05b","06","07"}
        if group in groups or (kind == 600 and group == "11" and obj.name.startswith("实心镜体 ·")):
            yield obj, group


def model_parts(kind):
    objects = list(source_objects(kind))
    if kind != 600:
        deps = bpy.context.evaluated_depsgraph_get()
        for obj, group in objects:
            yield obj, group, obj.evaluated_get(deps), deps, 0
        return

    scene = bpy.context.scene
    scene.frame_set(2)
    deps = bpy.context.evaluated_depsgraph_get()
    engaged = {obj.name: obj.evaluated_get(deps).matrix_world.copy() for obj, _ in objects}
    scene.frame_set(1)
    deps = bpy.context.evaluated_depsgraph_get()
    moving = []
    for obj, group in objects:
        evaluated = obj.evaluated_get(deps)
        moves = evaluated.matrix_world != engaged[obj.name]
        if moves:
            moving.append((obj, group))
        yield obj, group, evaluated, deps, int(moves)

    scene.frame_set(2)
    deps = bpy.context.evaluated_depsgraph_get()
    for obj, group in moving:
        yield obj, group, obj.evaluated_get(deps), deps, 2


def packed_enamel(mat, mesh):
    global NEXT_X
    if mat is None or not mat.node_tree:
        return None
    image_node = next((n for n in mat.node_tree.nodes if n.type == "TEX_IMAGE" and n.image
                       and n.image.name.startswith("Enamel wrap")),None)
    if image_node is None:
        return None
    link = image_node.inputs["Vector"].links
    name = link[0].from_node.uv_map if link and link[0].from_node.type == "UVMAP" else ""
    layer = mesh.uv_layers.get(name) if name else mesh.uv_layers.active
    if layer is None:
        return None
    if mat.name not in MASKS:
        image = image_node.image
        width,height = image.size
        pixels = np.empty(len(image.pixels),dtype=np.float32)
        image.pixels.foreach_get(pixels)
        w,h = min(width,1024),min(height,4064)
        xs = ((np.arange(w)+.5)*width/w).astype(int)
        ys = ((np.arange(h)+.5)*height/h).astype(int)
        mask = pixels.reshape(height,width,4)[ys[:,None],xs,0,None]
        chart = Chart("cap",w,h,0,1,(NEXT_X,16),ATLAS)
        NEXT_X += w+2*GUTTER
        chart.write((material_value(mat)*(1-mask)+np.array([212,212,207])*mask).astype(np.uint8))
        MASKS[mat.name] = chart
    return MASKS[mat.name],layer.data


def constant_glass(color, x):
    GLASS_ATLAS[496:512,x-10:x+11] = color
    return (x,504)


def export(kind, assets):
    global WIDTH, HEIGHT, ATLAS
    if kind != 100:
        WIDTH = HEIGHT = 1024 if kind == 600 else 2048
        ATLAS = np.zeros((HEIGHT,WIDTH,4),dtype=np.uint8)
        ATLAS[:,:,3] = 255
    faces = [[] for _ in range(6)]
    totals = {"source": 0, "optical": 0, "glass_objects": []}
    blank_glass = constant_glass((255,255,255,0),80)
    oled_glass = constant_glass((29,24,43,182),112)
    glass_origins = {"front": (8,8), "rear": (264,8), "inside": (8,264)}
    for key, origin in glass_origins.items():
        coating(Chart("cap",224,224,0,1,origin),kind==14,key!="inside")
    for obj, group, evaluated, deps, section in model_parts(kind):
        part = obj.name.split(" | ")[0]
        front = obj.name.startswith("E01")
        rear = obj.name.startswith({14:"E16",24:"E16",100:"E25",600:"E19"}[kind])
        optical = obj.name.startswith("E") and group == ("04" if kind in (14,24) else "05")
        tc = kind == 600 and group == "06"
        optical |= tc and obj.name.startswith(tuple(f"TC{i:02}" for i in range(1,8)))
        badge = kind == 14 and part == "06.06"
        cover = kind == 14 and part == "06.08"
        oled = "Planar OLED glass" in obj.name
        matrix = obj.matrix_world
        if kind == 600:
            matrix = Matrix.Translation((-437,0,0)) @ evaluated.matrix_world
        mesh = bpy.data.meshes.new_from_object(evaluated, preserve_all_data_layers=True, depsgraph=deps)
        mesh.transform(matrix)
        mesh.update()
        if not mesh.polygons:
            bpy.data.meshes.remove(mesh)
            continue
        totals["source"] += len(mesh.polygons)
        if group == "11":
            totals["solid_body_source_faces"] = len(mesh.polygons)
        if optical:
            totals["optical"] += 1
        if optical or cover or oled:
            totals["glass_objects"].append(obj.name)
        points = [v.co for v in mesh.vertices]
        lo, hi = min(p.x for p in points), max(p.x for p in points)
        radius = max(math.hypot(p.y, p.z) for p in points)
        radial = kind != 600 and group == "01" and len(mesh.polygons) > 800 and part not in {"06.05","06.02","05.02","03.04","01.03"}
        chart = None
        plaque_uv = None
        glass_charts = ({key: Chart("cap",224,224,0,radius*1.005,origin)
                         for key,origin in glass_origins.items()} if optical else {})
        if kind == 24 and part == "01.04":
            chart = Chart("cap", 256, 256, lo - 1, radius * 1.005)
            baked_surface(mesh, chart)
        elif badge:
            plaque_uv = plaque_backing(Chart("cap",300,250,0,1),mesh)
        elif cover:
            plaque_uv = plaque_glass(Chart("cap",224,224,0,1,(264,264)),points)
        elif radial:
            chart = Chart("radial", 1600, max(24, min(170, int((hi-lo) * 5))), lo - .02, hi + .02)
            baked_surface(mesh, chart)
        mesh.calc_loop_triangles()
        tessellation = {}
        for tri in mesh.loop_triangles:
            tessellation.setdefault(tri.polygon_index,[]).append(tuple(tri.vertices))
        if kind in (24,100):
            section = int(front or group == "01" and part.startswith("01."))
        materials = list(mesh.materials)
        if kind == 600:
            # R07 assigns the final PBR finish on each object while the mesh data keeps the white-model palette.
            slots = [slot.material for slot in evaluated.material_slots]
            materials[:len(slots)] = slots
        wraps = {i: packed_enamel(mat,mesh) for i,mat in enumerate(materials)}
        for p in mesh.polygons:
            mat = materials[p.material_index] if p.material_index < len(materials) else None
            name = mat.name if mat else ""
            cement = optical and name.startswith("Cement")
            is_glass = optical and (kind in (100,600) or cement or name.startswith(part+" |"))
            window = oled and "active area" in name and p.normal.z > .25
            coating_chart = glass_charts["front" if front and p.normal.x < 0
                                         else "rear" if rear and p.normal.x > 0 else "inside"] if is_glass else None
            output = faces[section + (3 if is_glass or cover or window else 0)]
            skin = chart and (chart.kind == "cap" or math.hypot(p.normal.y,p.normal.z) > .26)
            if "enamel" in name.lower():
                skin = None
            indices = list(p.vertices)
            if len(indices) == 4:
                diagonal = set(tessellation[p.index][0]) & set(tessellation[p.index][1])
                if indices[1] in diagonal:
                    indices = indices[1:] + indices[:1]
            for piece in (tessellation[p.index] if len(indices) > 4 else [indices]):
                vertices = [mesh.vertices[i].co.copy() for i in piece]
                texture = coating_chart or (chart if skin else None)
                wrap = wraps.get(p.material_index)
                if cement or window:
                    # Coincident cement interfaces retain their source geometry at zero opacity.
                    polygons = [list(zip(vertices,[blank_glass if cement else oled_glass]*len(vertices)))]
                    if window:
                        faces[section].append([(v-Vector((0,0,.16)),flat_uv(mat)) for v in vertices])
                elif wrap is not None:
                    tile, layer = wrap
                    uv_by_vertex = {mesh.loops[i].vertex_index: tile.texel(*layer[i].uv) for i in p.loop_indices}
                    polygons = [list(zip(vertices,[uv_by_vertex[i] for i in piece]))]
                elif plaque_uv is not None:
                    polygons = [list(zip(vertices,[plaque_uv[i] for i in piece]))]
                elif texture:
                    polygons = texture.polygons(vertices)
                else:
                    polygons = [list(zip(vertices,[flat_uv(mat)] * len(vertices)))]
                for polygon in polygons:
                    if len(polygon) <= 4:
                        output.append(polygon)
                    else:
                        for i in range(1, len(polygon) - 1):
                            output.append([polygon[j] for j in (0, i, i + 1)])
        bpy.data.meshes.remove(mesh)
    if kind in (24,100):
        trim = next(m for m in bpy.data.materials if m.name.startswith("Edge trim"))
        # Telescoping under-sleeves are hidden inside the original R05 shell at 24 mm.
        sleeve = ((1,32.6,-107,-73),(2,34.5,-103,-64)) if kind == 24 else ((1,42,-214,-144),)
        for section, r, x0, x1 in sleeve:
            def rim(x, i):
                a = math.tau * i / 56
                return Vector((x, r * math.sin(a), r * math.cos(a))), flat_uv(trim)
            for i in range(56):
                faces[section].append([rim(x0,i),rim(x1,i),rim(x1,i+1),rim(x0,i+1)])
    stem = f"z{kind}_hd"
    out = assets / "models" / "mesh"
    out.mkdir(parents=True, exist_ok=True)
    with (out / (stem + ".bin")).open("wb") as f:
        f.write(struct.pack(">4s6I", b"DSL3", *(len(q) for q in faces)))
        for i, section in enumerate(faces):
            size = (WIDTH,HEIGHT) if i<3 else (GLASS_SIZE,GLASS_SIZE)
            for face in section:
                if len(face) == 3:
                    face = [*face, face[-1]]
                for point, uv in face:
                    f.write(struct.pack(">3f2H", *point,
                                        *(round(c * 65535 / d) for c, d in zip(uv,size))))
    for atlas, suffix in ((ATLAS,""), (GLASS_ATLAS,"_glass")):
        name = stem + suffix
        image = bpy.data.images.new(name, width=atlas.shape[1], height=atlas.shape[0], alpha=bool(suffix))
        image.colorspace_settings.name = "sRGB"
        image.pixels.foreach_set((atlas / np.float32(255)).ravel())
        image.filepath_raw = str(assets / "textures" / "item" / (name + ".png"))
        image.file_format = "PNG"
        image.save()
    print(stem, "quads", [len(q) for q in faces], "atlas rows", NEXT_Y, totals)


if __name__ == "__main__":
    kind, target = sys.argv[sys.argv.index("--")+1:]
    export(int(kind), Path(target).resolve())
