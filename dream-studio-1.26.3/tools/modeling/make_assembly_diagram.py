"""Export model-derived contours and the optical cross-section for the assembly menu."""

import json
from itertools import product
from math import cos, radians, sin
from pathlib import Path

from PIL import Image, ImageChops, ImageDraw, ImageFilter


ASSETS = Path(__file__).resolve().parents[2] / "src/main/resources/assets/physical_camera"
OUTLINE_GRID = 224
GLASS_GRID = 448
MARGIN = 1/28
COLOR = "#91a5b2"
FACE = {"west": (0, 0), "east": (0, 1), "down": (1, 0),
        "up": (1, 1), "north": (2, 0), "south": (2, 1)}
GLASS = {"standard": "#cfdae2", "aspherical": "#79c9ed", "ed": "#edca58", "aspherical_ed": "#ec9e58"}
# Front to rear, traced from the optical construction diagram. Each row records
# the half-width plus the axial position at the edge and center of both surfaces.
ELEMENTS = (
    (136, 108, 74, 121, 84, "standard"),
    (123, 122, 85, 129, 125, "standard"),
    (94, 140, 134, 154, 142, "aspherical"),
    (69, 171, 178, 188, 186, "standard"),
    (67, 194, 188, 201, 208, "standard"),
    (67, 202, 209, 219, 223, "ed"),
    (66, 357, 344, 365, 357, "aspherical"),
    (66, 372, 364, 378, 369, "standard"),
    (67, 431, 415, 439, 442, "ed"),
    (64, 459, 450, 477, 456, "standard"),
    (59, 478, 456, 486, 487, "ed"),
    (63, 506, 518, 513, 522, "standard"),
    (67, 527, 523, 534, 543, "standard"),
    (72, 550, 554, 560, 570, "aspherical_ed"),
    (82, 603, 616, 641, 622, "aspherical"),
    (82, 642, 623, 647, 639, "standard"),
)


def project_element(element):
    bounds = (element["from"], element["to"])
    vertices = {key: [bounds[side][axis] for axis, side in enumerate(key)]
                for key in product((0, 1), repeat=3)}
    rotation = element.get("rotation")
    if rotation:
        axis = "xyz".index(rotation["axis"])
        a, b = (axis+1) % 3, (axis+2) % 3
        angle = radians(rotation["angle"])
        c, s = cos(angle), sin(angle)
        factor = 1 / c if rotation.get("rescale") else 1
        origin = rotation["origin"]
        for point in vertices.values():
            u, v = point[a] - origin[a], point[b] - origin[b]
            point[a] = origin[a] + factor * (u*c - v*s)
            point[b] = origin[b] + factor * (u*s + v*c)
    for face in element["faces"]:
        axis, side = FACE[face]
        quad = []
        for u, v in ((0, 0), (1, 0), (1, 1), (0, 1)):
            key = [0, 0, 0]
            key[axis], key[(axis+1) % 3], key[(axis+2) % 3] = side, u, v
            x, _, z = vertices[tuple(key)]
            # Top-down view with the lens facing the bottom of the panel.
            quad.append((-x, -z))
        yield quad


def load_model(name):
    path = ASSETS / "models/item" / f"{name}.json"
    return json.loads(path.read_text(encoding="utf-8"))["elements"]


def project(elements):
    return [face for element in elements for face in project_element(element)]


def fit_scale(quads):
    x, y = zip(*(point for quad in quads for point in quad))
    return (1-2*MARGIN)/max(max(x)-min(x), max(y)-min(y))


def center_on_canvas(quads, scale, grid):
    x, y = zip(*(point for quad in quads for point in quad))
    mid_x, mid_y = (min(x)+max(x))/2, (min(y)+max(y))/2
    return lambda x, y: (round(grid*(.5+scale*(x-mid_x))), round(grid*(.5+scale*(y-mid_y))))


def mask(quads, place, grid):
    image = Image.new("L", (grid,grid))
    draw = ImageDraw.Draw(image)
    for quad in quads:
        draw.polygon([place(x, y) for x, y in quad], fill=255)
    # Keep the exterior silhouette, including small details attached to it.
    ImageDraw.floodfill(image, (0, 0), 128)
    return image.point(lambda v: 0 if v == 128 else 255)


def stroke(shape):
    return ImageChops.subtract(shape, shape.filter(ImageFilter.MinFilter(5)))


def outline(alpha):
    image = Image.new("RGBA", alpha.size, COLOR)
    image.putalpha(alpha)
    return image.resize((GLASS_GRID,GLASS_GRID),Image.Resampling.NEAREST)


def draw_glass(draw, points, fill):
    draw.polygon(points,fill=fill)
    draw.line(points+points[:1],fill="#425461",width=1)


def cross_section(lens, place):
    x, y = zip(*(point for quad in lens for point in quad))
    front = max(y)
    front_x = [px for px, py in zip(x, y) if py > front-.35]
    axis = (min(front_x)+max(front_x))/2
    radius = (max(front_x)-min(front_x))/2
    rear = min(y)+.60
    span = front-.34-rear
    image = Image.new("RGBA", (GLASS_GRID,GLASS_GRID))
    draw = ImageDraw.Draw(image)
    samples = [i/64 for i in range(-64,65)]
    for half_width, a, b, c, d, material in ELEMENTS:
        def surface(edge, middle, t):
            axial = edge+(middle-edge)*(1-t*t)**.64
            return place(axis+t*half_width*radius/190, rear+(647-axial)*span/573)

        entry = [surface(a,b,t) for t in samples]
        exit = [surface(c,d,t) for t in reversed(samples)]
        draw_glass(draw,entry+exit,GLASS[material])

    interior = mask(lens,place,GLASS_GRID).filter(ImageFilter.MinFilter(9))
    image.putalpha(ImageChops.multiply(image.getchannel("A"),interior))
    return image


if __name__ == "__main__":
    body_elements = load_model("nikon_z8")
    mounted_elements = load_model("nikon_z8_z24_120_24")
    body = project(body_elements)
    lens = project(mounted_elements[len(body_elements):])
    combined = body+lens
    scale = fit_scale(combined)
    in_assembly = center_on_canvas(combined, scale, OUTLINE_GRID)
    bare = mask(body, center_on_canvas(body,scale,OUTLINE_GRID),OUTLINE_GRID)
    mounted = mask(combined,in_assembly,OUTLINE_GRID)
    output = ASSETS / "textures/gui"
    output.mkdir(parents=True, exist_ok=True)
    outline(stroke(bare)).save(output / "z8_plan.png")
    glass = cross_section(lens,center_on_canvas(combined,scale,GLASS_GRID))
    diagram = Image.alpha_composite(glass,outline(stroke(mounted)))
    diagram.save(output / "z8_with_lens_plan.png")
