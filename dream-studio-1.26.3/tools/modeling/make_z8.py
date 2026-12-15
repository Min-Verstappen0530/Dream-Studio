import base64
import io
import json
import math
from itertools import product
import random
import uuid
from pathlib import Path

import numpy as np
import voxel_profile
from PIL import Image, ImageDraw, ImageFont

ROOT = Path.cwd()
SOURCE_DIR = Path(__file__).resolve().parent
IN_PROJECT = SOURCE_DIR.parent.name == "tools"
PROJECT = SOURCE_DIR.parent.parent if IN_PROJECT else ROOT / "outputs/physical-camera"
ASSETS = PROJECT / "src/main/resources/assets/physical_camera"
EXPORT_ROOT = PROJECT / "build/model-assets" if IN_PROJECT else ROOT / "outputs"
EXPORT = EXPORT_ROOT / "nikon-z8-pixel"
ATLAS_SIZE = 256
TEXTURE_SIZE = 128
atlas = Image.new("RGBA", (ATLAS_SIZE, ATLAS_SIZE), (32, 35, 40, 255))
elements = []
rotations = {}
texture_x = texture_y = 0
shelf_height = 0
rng = random.Random(8200)


def swatch(width, height, color, noise=0):
    tile = Image.new("RGB", (width, height))
    pixels = []
    for _ in range(width * height):
        change = rng.choice((-noise, 0, 0, noise)) if noise else 0
        pixels.append(tuple(max(0, min(255, c + change)) for c in color))
    tile.putdata(pixels)
    return tile


def pack(tile):
    global texture_x, texture_y, shelf_height
    width, height = tile.size
    if texture_x + width + 2 > ATLAS_SIZE:
        texture_x = 0
        texture_y += shelf_height
        shelf_height = 0
    if texture_y + height + 2 > ATLAS_SIZE:
        raise ValueError("Texture atlas is full")
    x, y = texture_x + 1, texture_y + 1
    # Extrude the edges for sprite filtering and mipmaps.
    edge_x = np.clip(np.arange(-1, width + 1), 0, width - 1)
    edge_y = np.clip(np.arange(-1, height + 1), 0, height - 1)
    extended = np.asarray(tile)[edge_y[:, None], edge_x]
    atlas.paste(Image.fromarray(extended), (x - 1, y - 1))
    texture_x += width + 2
    shelf_height = max(shelf_height, height + 2)
    return x, y, x + width, y + height


MOSAIC_COLORS = {"1":"#9ca5ad","2":"#c4c9ce","3":"#e0e3e7"}
MOSAIC_GLYPHS = (
    ("232","2.1","112"), ("12.","2.2","321"), ("221","1.3",".22"),
    ("121","223","2.1"), (".22","321","1.2"), ("32.","221",".12"),
)

# The three body markings use readable bitmaps on the existing texture grid.
NIKON_LETTERS = (
    ("#...#", "##..#", "#.#.#", "#..##", "#...#", "#...#"),
    ("#", ".", "#", "#", "#", "#"),
    ("#...", "#...", "#..#", "#.#.", "##..", "#.##"),
    ("...", "...", "###", "#.#", "#.#", "###"),
    ("...", "...", "##.", "#.#", "#.#", "#.#"),
)
NIKON_MARK = tuple("."*shift + ".".join(row) for shift, row in
                   zip((1,1,0,0,0,0), zip(*NIKON_LETTERS)))
Z_MARK = (".#####", "....#.", "...#..", "..#...", "#####.")
EIGHT_MARK = (".###.", "#...#", ".###.", "#...#", ".###.")
Z8_MARK = tuple(z+"."+eight for z, eight in zip(Z_MARK,EIGHT_MARK))


def bitmap(tile, mark, left, top, color):
    draw = ImageDraw.Draw(tile)
    for row, line in enumerate(mark):
        for column, pixel in enumerate(line):
            if pixel == "#":
                x, y = left + 2*column, top + 2*row
                draw.rectangle((x,y,x+1,y+1), fill=color)


def mosaic_pixels(label):
    """Use one pixel cluster per character, with the relative widths of the original inscription."""
    widths = {" ":2, "I":1, "i":1, "l":1, "M":4, "W":4, "N":4, "1":2,
              ".":1, ":":1, "/":2, "-":2, "–":3}
    runs = [(letter,widths.get(letter,3)) for letter in label]
    span = sum(width for _,width in runs)+len(runs)-1
    pixels = []
    cursor = 0
    for letter,width in runs:
        if letter in "-–":
            pixels.extend((cursor+column,1,"2") for column in range(width))
        elif letter in ".:":
            pixels.extend((cursor,row,"2") for row in ((2,) if letter=="." else (0,2)))
        elif letter != " ":
            for row, line in enumerate(MOSAIC_GLYPHS[ord(letter)%len(MOSAIC_GLYPHS)]):
                for column in range(width):
                    shade = line[column*len(line)//width]
                    if shade != ".":
                        pixels.append((cursor+column,row,shade))
        cursor += width+1
    return span,pixels


def plates():
    front = swatch(85, 59, (35, 37, 40), 4)
    d = ImageDraw.Draw(front)
    for y in range(12):
        tone = 53 - int(y * .8)
        d.line((0, y, 84, y), fill=(tone, tone+2, tone+5))
    d.line((1, 57, 83, 57), fill="#282a2d")
    d.line((1, 58, 83, 58), fill="#18191d")

    grip = swatch(28, 70, (33, 36, 40), 5)
    d = ImageDraw.Draw(grip)
    for y in range(70):
        for x in range(28):
            value = 8 - int(abs(x - 12) * 0.65)
            d.point((x, y), tuple(max(0, c + value) for c in grip.getpixel((x, y))))
    d.line([(0, 13), (4, 15), (7, 18), (12, 19), (17, 17)], fill="#84282b", width=4)
    d.line([(0, 12), (4, 14), (7, 17), (12, 18), (17, 16)], fill="#c84138", width=2)

    crest = swatch(56, 37, (41, 44, 48))
    d = ImageDraw.Draw(crest)
    for y in range(37):
        shade = 44 + max(0, 9 - abs(y-11))
        d.line((0,y,55,y), fill=(shade, shade+2, shade+5))
    bitmap(crest, NIKON_MARK, 7, 16, "#dde1e5")
    d.line((5, 35, 50, 35), fill="#2b2d31")

    # The dark mask is under the glass. The surrounding plastic is separate geometry.
    screen = swatch(58, 39, (10, 11, 13))
    d = ImageDraw.Draw(screen)
    for y in range(3, 36):
        for x in range(3, 55):
            reflected = max(0, 25 - int((x * .25 + y * .78) / 3) * 3)
            d.point((x,y), fill=(18+reflected,20+reflected,23+reflected))

    rear = swatch(52, 35, (38, 42, 47), 3)
    d = ImageDraw.Draw(rear)
    for x, y in [(5, 4), (10, 4), (34, 4), (40, 4), (43, 11), (43, 17),
                 (39, 27), (46, 27), (39, 32), (46, 32)]:
        d.rectangle((x - 1, y - 1, x + 1, y + 1), fill="#101319")
        d.line((x - 1, y - 1, x + 1, y - 1), fill="#777f87")
    d.rectangle((48, 8, 51, 31), fill="#26292f")

    ports = swatch(20, 28, (34, 37, 42), 3)
    d = ImageDraw.Draw(ports)
    for y, h in [(3, 9), (14, 11)]:
        d.rectangle((4, y, 15, y + h), fill="#202328", outline="#525962")
        d.line((5, y + h, 15, y + h), fill="#101318")
        d.line((13, y + 3, 13, y + 6), fill="#87909a")

    top = swatch(14, 13, (27, 33, 39))
    d = ImageDraw.Draw(top)
    d.rectangle((0, 0, 13, 12), outline="#0e1013")
    d.rectangle((1, 1, 12, 11), outline="#121418")
    d.polygon([(2,2),(8,2),(11,6),(11,8),(2,4)], fill="#333a43")

    mounts = swatch(80, 80, (145, 152, 159))
    d = ImageDraw.Draw(mounts)
    for y in range(80):
        for x in range(80):
            u, v = x - 39.5, y - 39.5
            r = math.hypot(u, v)
            shine = math.sin(math.atan2(v, u) * 2 - 0.5)
            shade = int(179 - v * .54 + shine * 18 + (int(r * 2) % 4) * 3)
            if r > 38.7 or r < 33:
                shade -= 32
            d.point((x, y), fill=(shade, shade + 4, shade + 8))
    for angle in (43, 133, 223, 313):
        x = round(39.5 + 36 * math.cos(math.radians(angle)))
        y = round(39.5 + 36 * math.sin(math.radians(angle)))
        d.ellipse((x-2, y-2, x+2, y+2), fill="#cdd1d3", outline="#43484f")
        d.line((x-1, y, x+1, y), fill="#373c43")
        d.line((x, y-1, x, y+1), fill="#373c43")

    sensor = swatch(48, 32, (31, 51, 42))
    d = ImageDraw.Draw(sensor)
    # Colour anchors sampled inside the glass in the straight-on reference.
    anchors = np.array([
        [(93,107,66),(78,81,88),(69,61,66),(63,61,54),(54,74,49),(50,61,48)],
        [(45,105,69),(83,106,84),(69,74,108),(53,59,76),(47,64,51),(63,66,51)],
        [(28,81,55),(40,99,68),(71,100,86),(59,89,99),(39,61,71),(39,63,42)],
        [(34,74,35),(36,84,58),(43,92,59),(56,85,66),(53,81,71),(33,59,58)],
        [(45,64,42),(42,68,40),(36,77,50),(57,71,42),(49,63,44),(41,67,48)]
    ])
    for y in range(1, 31):
        py = (y-1)/29*3.999
        row = anchors[int(py)]*(1-py%1) + anchors[int(py)+1]*(py%1)
        for x in range(1, 47):
            px = (x-1)/45*4.999
            color = row[int(px)]*(1-px%1) + row[int(px)+1]*(px%1)
            d.point((x,y), tuple(int(round(c/5)*5) for c in color))
    # A narrow cool reflection at the right edge follows the close-up without the red glare.
    d.line((46,3,46,28), fill="#31647a")
    d.line((47,3,47,28), fill="#213741")
    d.line((2,1,45,1), fill="#353c4c")
    d.line((1,30,46,30), fill="#3c3431")

    finder = swatch(15, 13, (22, 25, 31))
    d = ImageDraw.Draw(finder)
    d.ellipse((0, 0, 14, 12), fill="#242a34", outline="#646d79")
    d.ellipse((2, 2, 12, 10), fill="#131a25", outline="#384452")
    d.rectangle((4, 4, 10, 8), fill="#29313c")
    d.line((5, 5, 9, 5), fill="#5c5547")
    d.line((5, 7, 9, 7), fill="#192833")
    finder = finder.resize((30,26), Image.Resampling.NEAREST)

    return {name: pack(tile) for name, tile in locals().copy().items() if isinstance(tile, Image.Image)}


P = plates()
M = {key: pack(swatch(4, 4, rgb, noise)) for key, rgb, noise in [
    ("body", (49, 54, 61), 4), ("shell", (62, 68, 76), 3), ("rubber", (42, 46, 51), 7),
    ("edge", (29, 33, 39), 2), ("black", (21, 24, 30), 1), ("metal", (132, 143, 154), 5),
    ("rim", (68, 77, 87), 3), ("dial", (69, 75, 82), 4), ("red", (204, 62, 55), 3),
    ("light", (161, 174, 185), 0), ("green", (89, 169, 115), 1),
    ("baffle", (22, 25, 31), 1), ("gasket", (52, 56, 62), 2),
    ("gold", (189, 149, 78), 2), ("gold_light", (244, 213, 137), 0),
    ("chamber_cast", (50, 48, 47), 2), ("chamber_step", (35, 35, 37), 1),
    ("chamber_deep", (25, 26, 30), 0),
    ("letter_mid", (196, 201, 206), 0), ("letter_light", (224, 227, 231), 0)]}
for key, mark, base_color, color in (("front_z", Z_MARK, (49,54,61), "#cbd0d4"),
                                    ("top_z8", Z8_MARK, (62,68,76), "#d8dce0")):
    tile = swatch(len(mark[0])*2, len(mark)*2, base_color)
    bitmap(tile, mark, 0, 0, color)
    P[key] = pack(tile)


FACES = ("north", "south", "west", "east", "up", "down")


def box(name, a, b, material="body", *, rotation=None, **overrides):
    assert all(-16 <= u < v <= 32 for u, v in zip(a, b)), (name, a, b)
    faces = {face: overrides.get(face, M[material]) for face in FACES}
    if rotation is not None:
        rotations[len(elements)] = rotation
    elements.append((name, a, b, {side: uv for side, uv in faces.items() if uv is not None}))


def crop(tile, x0, y0, x1, y1):
    u, v, U, V = tile
    return u + x0 * (U-u), v + y0 * (V-v), u + x1 * (U-u), v + y1 * (V-v)


MOUNT_X, MOUNT_Y = 6.47, 6.69
RING_FACE, SENSOR_FACE = 5.54, 7.17


def circle_half(radius, dy):
    return round(math.sqrt(max(0, radius * radius - dy * dy)) * 32) / 32


def stepped_half(radius, y, step=.25):
    band_centre = (math.floor(y/step)+.5)*step
    return round(circle_half(radius,band_centre)/step)*step


def stepped_profile(radius, bore=0, step=.25, west_flat=None, *, exact_bore=False):
    """Sample an annulus on a common XY lattice, including its bore."""
    rows = []
    bands = round(radius/step)
    for row in range(-bands,bands):
        y = (row+.5)*step
        outer = stepped_half(radius,y,step)
        limit = outer if exact_bore else max(0,outer-step)
        inner = min(limit,stepped_half(bore,y,step))
        left = -outer
        if west_flat is not None and west_flat[0] <= y < west_flat[1]:
            left = west_flat[2]
        spans = ((left,-inner),(inner,outer)) if inner else ((left,outer),)
        rows.append(tuple((a,b) for a,b in spans if a < b))
    for row, spans in enumerate(rows):
        below = rows[row-1] if row else ()
        above = rows[row+1] if row+1 < len(rows) else ()
        lo = (row-bands)*step
        for left,right in spans:
            cuts = sorted({left,right,*[x for span in below+above for x in span if left < x < right]})
            for a,b in zip(cuts,cuts[1:]):
                mid = (a+b)/2
                yield a,b,lo,lo+step,a==left,b==right,(
                    not any(x < mid < y for x,y in below),
                    not any(x < mid < y for x,y in above))


def annulus(name, outer, inner, z0, z1, material, tile=None):
    for start,end,lo,hi,west,east,(down,up) in stepped_profile(outer,inner):
        face = crop(tile, .5-end/(2*outer), .5-hi/(2*outer),
                    .5-start/(2*outer), .5-lo/(2*outer)) if tile else M[material]
        box(name,(MOUNT_X+start,MOUNT_Y+lo,z0),(MOUNT_X+end,MOUNT_Y+hi,z1),material,
            north=face,south=None,west=M[material] if west else None,east=M[material] if east else None,
            down=M[material] if down else None,up=M[material] if up else None)


def front_shell():
    # Sampled from the registered STL and textured FBX at the existing body scale.
    x0, x1, y0, y1 = .92, 15.22, 2.10, 11.035
    hole = 2.72
    # Height, front and rear side limits, front depth and rear bevel depth.
    profile = np.array([
        (2.10,2.10,15.02,1.20,15.12,6.42,9.80),
        (2.35,1.74,15.18,1.04,15.22,6.21,10.05),
        (2.65,1.52,15.20, .98,15.22,6.13,10.40),
        (3.13,1.38,15.20, .94,15.22,6.10,10.55),
        (8.92,1.26,15.21, .94,15.22,6.17,10.55),
        (9.67,1.22,15.20, .94,15.20,6.24,10.51),
        (10.30,1.36,15.07,1.00,15.14,6.32,10.27),
        (10.70,1.55,14.84,1.09,14.91,6.46,9.94),
        (11.00,1.69,14.42,1.22,14.65,6.61,9.58),
        (11.035,1.72,14.36,1.25,14.60,6.64,9.54),
    ])
    edges = sorted({y0, y1, *(float(y) for y in profile[:,0]),
                    *(MOUNT_Y+hole*(2*i/20-1) for i in range(21))})
    for lo, hi in zip(edges, edges[1:]):
        mid = (lo+hi)/2
        left_limit, right_limit, rear_left, rear_right, front_z, back_z = (
            float(np.interp(mid, profile[:,0], column)) for column in profile.T[1:])
        opening = circle_half(hole, mid-MOUNT_Y)
        spans = ((left_limit, MOUNT_X-opening), (MOUNT_X+opening, right_limit)) if opening else ((left_limit, right_limit),)
        for left, right in spans:
            face = crop(P["front"], max(0,(x1-right)/(x1-x0)), (y1-hi)/(y1-y0),
                        min(1,(x1-left)/(x1-x0)), (y1-lo)/(y1-y0))
            box("Front casting around throat", (left, lo, front_z), (right, hi, 7.38),
                "body", north=face, south=None)
        for left, right, z0, z1 in [(rear_left,rear_right,7.38,back_z-.52),
                                   (rear_left+.24,rear_right-.28,back_z-.52,back_z)]:
            back = crop(P["rear"], (left-x0)/(x1-x0), (y1-hi)/(y1-y0),
                        (right-x0)/(x1-x0), (y1-lo)/(y1-y0))
            box("Rear casting contour", (left, lo, z0), (right, hi, z1), "body", south=back)


def disc(name, x, y, z0, z1, radius, strips, material, tile=None, rear=False, *, power=2):
    for band in range(strips):
        low, high = band / strips, (band + 1) / strips
        v = max(0, abs((low + high) - 1) - 0.03)
        half = round((1-v**power)**(1/power)*radius*4)/4
        face = M[material]
        if tile is not None:
            u0, v0, u1, v1 = tile
            fraction = 0.5 * half / radius
            face = (u0 + (u1 - u0) * (0.5 - fraction), v0 + (v1 - v0) * (1 - high),
                    u0 + (u1 - u0) * (0.5 + fraction), v0 + (v1 - v0) * (1 - low))
        box(f"{name} {band + 1}", (x - half, y + radius * (2 * low - 1), z0),
            (x + half, y + radius * (2 * high - 1), z1), material,
            **({"south": face, "north": None} if rear else
               {"north": face, "south": None}))


front_shell()
box("Port door assembly", (.88, 3.13, 7.43), (1.06, 9.62, 9.91),
    "body", west=P["ports"])
box("Card door seam", (15.13, 3.25, 7.42), (15.24, 9.60, 9.55), "edge")
box("Card door outer surface", (15.20, 3.42, 7.56), (15.30, 9.43, 9.39), "rubber")
box("Card door grip", (15.28, 5.10, 8.98), (15.34, 7.63, 9.10), "gasket")
box("Bottom plate seam", (1.91, 2.025, 6.43), (14.67, 2.13, 9.73), "edge")
# Four cast sections surround a real opening in the flat shoulder.
for x0,z0,x1,z1 in ((8.83,6.57,14.30,6.96),(8.83,9.37,14.30,9.72),
                     (8.83,6.96,9.95,9.37),(13.19,6.96,14.30,9.37)):
    box("Status screen shoulder", (x0,10.98,z0),(x1,11.18,z1),"shell")
box("Flush shoulder status glass", (9.95,11.03,6.96),(13.19,11.155,9.37),
    "black",up=P["top"])
box("Mode-button shoulder", (1.43, 10.98, 6.66), (4.36, 11.25, 9.62), "shell")
box("Front Z badge", (2.11,10.53,6.34), (2.91,10.99,6.70), "body", north=P["front_z"])
box("Top Z 8 badge", (13.26,11.17,8.76), (14.18,11.184,9.18), "shell",
    up=P["top_z8"], north=None, south=None, east=None, west=None, down=None)

# Each row uses a quarter-unit depth staircase through both registered scans.
# The indentation below the brow separates the index-finger rest from the palm.
grip_heights = (2.08,2.42,3.18,5.03,6.43,7.18,8.38,9.25,9.75,10.25,10.72,11.20)
grip_depths = (
    (0,0,0,5.75,3.75,3.50,3.50,3.50,3.50,3.75,4.25,5.00),
    (0,0,0,5.75,3.75,3.50,3.25,3.25,3.50,3.75,4.00,4.75),
    (0,0,0,5.75,3.50,3.25,3.25,3.25,3.25,3.50,4.00,4.75),
    (0,0,0,5.75,3.50,3.25,3.25,3.25,3.25,3.50,4.00,4.75),
    (0,0,0,5.75,3.75,3.50,3.50,3.50,3.75,3.75,4.25,4.75),
    (0,0,0,5.00,3.75,3.75,3.50,3.75,3.75,4.00,4.25,5.00),
    (5.00,3.75,3.50,3.25,3.25,3.25,3.25,3.25,3.50,3.75,4.00,5.00),
    (5.50,4.00,3.50,3.50,3.25,3.25,3.50,3.50,3.75,3.75,4.25,5.00),
    (5.75,4.00,3.50,3.50,3.75,3.75,3.75,3.75,4.00,4.25,4.75,6.00),
    (6.00,4.25,4.25,4.00,3.75,3.75,4.00,4.00,4.50,5.00,5.50,0),
    (6.25,5.25,5.25,5.00,4.75,4.75,5.00,5.50,5.75,6.00,0,0),
)
for lo, hi, depths in zip(grip_heights, grip_heights[1:], grip_depths):
    for i, z in enumerate(depths):
        if not z:
            continue
        left, right = 10.75 + i*.375, 10.75 + (i+1)*.375
        u0, u1 = 1-(i+1)/12, 1-i/12
        v0, v1 = (11.20-hi)/9.12, (11.20-lo)/9.12
        material = "shell" if lo >= 10.25 else "rubber"
        front = M["shell"] if material == "shell" else crop(P["grip"], u0,v0,u1,v1)
        west = crop(P["grip"], u1-.04,v0,u1,v1)
        east = crop(P["grip"], u0,v0,u0+.04,v1)
        box("Grip cast profile", (left,lo,z), (right,hi,6.75 if lo >= 10.72 else 6.47),
            material, north=front, west=west, east=east, south=None)
box("Shutter platform", (11.44, 10.94, 5.22), (13.77, 11.24, 6.58), "shell")
box("Front command dial well", (12.20, 9.81, 3.65), (13.83, 10.25, 4.18), "edge")
box("Front command dial", (12.31, 9.85, 3.59), (13.76, 10.19, 4.12), "black")
for i in range(9):
    x = 12.35 + .162*i
    box("Front dial rib", (x, 9.87, 3.55), (x+.071, 10.17, 3.62), "dial")
box("Power switch lever", (13.19, 11.30, 5.19), (13.59, 11.43, 5.52), "dial")
box("Card activity light", (13.67, 11.17, 9.38), (13.89, 11.21, 9.54), "green")
def round_top(name, x, y0, y1, z, radius, material, strips=9):
    step = 2*radius/(strips+1)
    for a,b,lo,hi,faces in voxel_profile.boundary(radius,0,step):
        box(name,(x+a,y0,z+lo),(x+b,y1,z+hi),material,down=None,
            west=M[material] if faces["west"] else None,
            east=M[material] if faces["east"] else None,
            north=M[material] if faces["down"] else None,
            south=M[material] if faces["up"] else None)

round_top("Shutter power collar", 12.71, 11.22, 11.37, 5.70, .72, "black", 13)
round_top("Shutter upper rim", 12.71, 11.37, 11.44, 5.70, .52, "gasket")
round_top("Shutter release", 12.71, 11.44, 11.51, 5.70, .42, "dial")
round_top("Record button surround", 11.57, 11.22, 11.36, 6.25, .30, "black", 7)
round_top("Record button", 11.57, 11.36, 11.43, 6.25, .19, "red", 7)
round_top("ISO button", 12.43, 11.22, 11.36, 6.54, .24, "black", 7)
round_top("Exposure compensation", 13.56, 11.22, 11.36, 6.48, .23, "dial", 7)
round_top("Mode dial base", 2.74, 11.23, 11.37, 7.96, 1.15, "edge")
round_top("Mode dial keypad", 2.74, 11.37, 11.44, 7.96, .91, "dial")
for x, z in [(2.05, 7.96), (3.32, 7.96), (2.72, 7.27), (2.72, 8.66)]:
    round_top("Mode button", x, 11.44, 11.51, z, .16, "gasket", 7)

def viewfinder_housing():
    # The wide brow comes forward over the ring, then recedes into the finder roof.
    for lo, hi, limit, depth in [(9.35,9.69,3.27,5.95), (9.69,10.04,3.13,5.91),
                                  (10.04,10.32,2.98,5.81), (10.32,10.64,2.80,5.74)]:
        opening = circle_half(3.65, lo-MOUNT_Y)
        for left, right in [(MOUNT_X-limit, MOUNT_X-opening), (MOUNT_X+opening, MOUNT_X+limit)]:
            if right-left > .10:
                box("Viewfinder brow flare", (left,lo,depth), (right,hi,7.89), "edge", south=None)
    for lo,hi,left,right,front in [(10.35,10.68,4.02,8.93,5.77),
                                    (10.68,10.94,4.05,8.90,5.57),
                                    (10.94,11.26,4.14,8.80,5.52),
                                    (11.26,11.62,4.25,8.69,5.57)]:
        box("Viewfinder brow bridge", (left,lo,front), (right,hi,7.57), "edge", south=None)
    for lo,hi,left,right,front,back in [(10.91,11.62,4.11,8.82,7.26,10.73),
                                       (11.62,12.22,4.34,8.62,6.85,10.73),
                                       (12.22,12.75,4.53,8.40,7.38,10.65),
                                       (12.75,13.15,4.74,8.19,7.75,10.55),
                                       (13.15,13.36,4.99,7.95,8.14,10.32),
                                       (13.36,13.54,5.19,7.75,8.46,10.15)]:
        box("Viewfinder casting", (left,lo,front), (right,hi,back), "body", up=M["shell"])
    # Join the pitch of the centre face with shoulders at the existing stair spacing.
    base, nose = 11.61, 5.70
    for left, right, top in [(4.18,4.42,11.95), (4.42,4.67,12.32), (4.67,4.92,12.74),
                             (4.92,5.17,13.06), (5.17,7.79,13.28),
                             (7.79,8.04,13.06), (8.04,8.29,12.74),
                             (8.29,8.54,12.32), (8.54,8.78,11.95)]:
        local_top = base + (top-base)*math.sqrt(2)
        panel_uv = crop(P["crest"], (8.78-right)/4.60, 1-(top-base)/1.67, (8.78-left)/4.60, 1)
        box("Viewfinder sloped shell", (left,base,nose), (right,local_top,nose+1.68), "body",
            north=panel_uv, rotation={"origin":[MOUNT_X,base,nose], "axis":"x", "angle":45})


viewfinder_housing()
box("Hot shoe contact plate", (5.43, 13.53, 8.45), (7.63, 13.64, 10.00), "edge")
for x in (5.52, 7.33):
    box("Hot shoe rail", (x, 13.64, 8.47), (x + 0.27, 13.78, 9.89), "metal")
box("Hot shoe centre contact", (6.39, 13.64, 8.93), (6.65, 13.71, 9.19), "light")

annulus("Outer mount surround", 3.63, 2.70, 5.95, 6.24, "gasket")
annulus("Mount flange base", 3.46, 2.69, 5.69, 5.96, "black")
annulus("Silver bayonet flange", 3.23, 2.68, RING_FACE, 5.70, "metal", P["mounts"])
annulus("Recessed round throat", 2.78, 2.60, 6.25, 6.59, "baffle")
for x, y, w, h in [(4.56,8.28,.62,.12), (7.79,8.28,.62,.12), (5.97,4.29,1.00,.17)]:
    box("Bayonet locking tab", (x, y, 5.83), (x+w, y+h, 6.24), "rim")
def chamber_rebate(name, outer, aperture, z0, z1, material):
    x0,y0,x1,y1 = outer
    left,bottom,right,top = aperture
    for xa,ya,xb,yb in [(x0, y0, left, y1), (right, y0, x1, y1),
                       (left,y0,right,bottom), (left,top,right,y1)]:
        box(name, (xa,ya,z0), (xb,yb,z1), material, south=None)


# Adjacent recessed ledges, with each aperture cut into the back of the previous one.
# The bottom and top ledges are broader than the short side ledges in the photos.
chamber_rebate("Chamber cast shelf", (3.78,4.42,9.16,8.98), (4.24,5.06,8.70,8.28),
               6.56,6.76,"chamber_cast")
chamber_rebate("First recessed rectangular step", (4.22,5.04,8.72,8.30),
               (4.44,5.25,8.50,8.08), 6.76,6.92,"chamber_step")
chamber_rebate("Second recessed rectangular step", (4.42,5.23,8.52,8.10),
               (4.57,5.37,8.37,7.97), 6.92,7.05,"baffle")
chamber_rebate("Deepest sensor seat", (4.55,5.35,8.39,7.99),
               (4.67,5.48,8.27,7.89), 7.05,7.24,"chamber_deep")
box("Sensor chamber rear", (4.25, 5.15, 7.26), (8.69, 8.24, 7.38), "black")
box("CMOS filter stack", (4.69, 5.50, SENSOR_FACE), (8.25, 7.87, 7.28), "black", north=P["sensor"])
# A slim spring plate is set into the right-hand ledge when viewed from the front.
box("Recessed side spring plate", (4.04,6.04,6.54), (4.17,7.25,6.61), "gasket")
def mount_contact_positions():
    for i in range(11):
        x = 4.99+i*.281
        yield x,8.74-.115*(x-MOUNT_X)**2


for x,y in mount_contact_positions():
    box("Contact rail", (x-.15,y-.095,6.36), (x+.15,y+.13,6.63), "chamber_step")
    box("Contact rail lower seam", (x-.15,y-.15,6.46), (x+.15,y-.095,6.61), "chamber_deep")
    box("Gold lens contact", (x-.043,y,6.23), (x+.078,y+.101,6.40), "gold", north=M["gold_light"])
box("White alignment index", (3.40, 8.61, 5.92), (3.53, 8.74, 6.23), "light")
box("Raised remote socket cover", (1.62, 8.16, 5.94), (2.36, 9.25, 6.25), "edge")
disc("Remote terminal inset", 2.01, 8.69, 5.85, 5.94, .30, 7, "dial")
box("Lens release", (2.64, 5.57, 6.07), (3.08, 6.35, 6.29), "dial")
for y in (5.03, 6.08):
    box("Front function button", (10.13, y, 6.03), (10.60, y + 0.42, 6.25), "dial")

for lo, hi, inset, end in [(9.19,9.43,.48,11.18), (9.43,9.69,.22,11.36),
                           (9.69,12.60,0,11.36), (12.60,13.00,.12,11.31),
                           (13.00,13.26,.37,11.00), (13.26,13.46,.75,10.64)]:
    box("Viewfinder rear casting", (4.20+inset,lo,10.17), (8.65-inset,hi,end), "edge")
disc("Eyecup shoulder", 6.42, 11.43, 11.31, 11.64, 1.80, 13, "gasket", rear=True, power=2.6)
disc("Eyecup", 6.42, 11.43, 11.62, 11.92, 1.57, 13, "black", P["finder"], rear=True, power=2.6)
box("EVF diopter dial", (8.50, 11.77, 9.65), (8.77, 12.39, 10.26), "gasket")
for y in (11.86, 12.05, 12.24):
    box("Diopter knurl", (8.77, y, 9.72), (8.85, y+.075, 10.21), "dial")
box("LCD tilting frame", (1.69, 2.68, 10.36), (10.38, 8.66, 10.91), "edge")
box("LCD face glass", (2.04, 3.01, 10.906), (10.03, 8.35, 10.965), "black", south=P["screen"])
box("Recessed LCD hinge", (1.65, 4.12, 10.61), (1.90, 7.25, 10.79), "edge")
box("Thumb grip backing", (13.33,3.21,10.52), (14.45,9.64,10.67), "edge")
for lo, hi, left, right, depth in [
    (3.22,3.47,13.61,14.30,10.76),(3.47,6.22,13.54,14.42,10.82),
    (6.22,7.47,13.45,14.43,10.87),(7.47,9.22,13.31,14.43,10.97),(9.22,9.62,13.40,14.35,10.90)
]:
    box("Rear thumb grip", (left,lo,10.64), (right,hi,depth), "rubber")
disc("Rear selector", 11.93, 5.46, 10.91, 11.03, 0.77, 7, "black", rear=True)
box("Rear selector OK button", (11.67, 5.23, 11.023), (12.19, 5.69, 11.17), "dial")
for name, x, y, radius in [("Joystick",11.45,7.75,.33), ("Info",11.40,6.76,.26),
                            ("AF-ON",11.90,9.49,.34), ("DISP",10.38,9.55,.39),
                            ("Zoom",11.25,4.36,.26), ("Menu",12.57,4.36,.26),
                            ("Thumbnail",11.25,3.49,.24), ("Playback",12.57,3.49,.24),
                            ("Protect",2.33,9.69,.29), ("Delete",3.39,9.69,.29)]:
    disc(name+" bezel", x, y, 10.38, 10.72, radius+.08, 7, "black", rear=True)
    disc(name, x, y, 10.72, 10.81, radius, 7, "dial", rear=True)
for x,y,label,width in [(11.40,6.76,"i",.055), (10.38,9.55,"DISP",.47), (11.90,9.49,"AF-ON",.45),
                         (11.25,4.36,"+",.13), (12.57,4.36,"MENU",.33), (12.57,3.49,"▶",.13)]:
    span,pixels = mosaic_pixels(label)
    unit = width/span
    for dx,dy,shade in pixels:
        u, v = x-width/2+dx*unit, y+(.5-dy)*unit
        box("Control button mosaic", (u,v,10.81), (u+unit,v+unit,10.816), "light",
            south=M[{"1":"light","2":"letter_mid","3":"letter_light"}[shade]],
            north=None, east=None, west=None, up=None, down=None)
box("Rear dial", (12.23, 9.73, 10.28), (14.10, 10.15, 10.84), "black")
for i in range(6):
    x = 12.34 + 0.27 * i
    box("Rear dial knurl", (x, 9.79, 10.84), (x + 0.12, 10.10, 10.90), "rim")

for x in (.44, 14.98):
    box("Strap eyelet top", (x, 10.35, 7.82), (x + .78, 10.50, 8.52), "metal")
    box("Strap eyelet base", (x, 9.91, 7.82), (x + .78, 10.04, 8.52), "metal")
    outside = x if x < 8 else x + .62
    box("Strap eyelet bridge", (outside, 10.03, 7.83), (outside + .16, 10.36, 8.51), "rim")
box("Tripod fitting", (6.04, 2.01, 8.0), (7.08, 2.05, 9.0), "metal")
box("Tripod socket centre", (6.34, 1.99, 8.27), (6.78, 2.01, 8.73), "black")

DISPLAY = {
    "gui": {"rotation": [24, 150, 0], "scale": [0.97, 0.97, 0.97]},
    "ground": {"translation": [0, 2.5, 0], "scale": [0.47, 0.47, 0.47]},
    "fixed": {"rotation": [0, 180, 0], "scale": [0.99, 0.99, 0.99]},
    "thirdperson_righthand": {"rotation": [-90, 180, 180], "translation": [0, 2.1, 0], "scale": [0.51] * 3},
    "thirdperson_lefthand": {"rotation": [-90, 180, 180], "translation": [0, 2.1, 0], "scale": [0.51] * 3},
    "firstperson_righthand": {"rotation": [0, 0, 0], "translation": [0, 0, 0], "scale": [1] * 3},
    "firstperson_lefthand": {"rotation": [0, 0, 0], "translation": [0, 0, 0], "scale": [1] * 3},
}


def fit_display(elements, rotation, span, *, frame=False):
    """Fit posed cuboid bounds in model pixels, with z clearance for the frame backing."""
    def matrix(axis, degrees):
        a = math.radians(degrees)
        c,s = math.cos(a),math.sin(a)
        return np.array(((1,0,0),(0,c,-s),(0,s,c)) if axis == "x" else
                        ((c,0,s),(0,1,0),(-s,0,c)) if axis == "y" else
                        ((c,-s,0),(s,c,0),(0,0,1)))

    full = matrix("x",rotation[0]) @ matrix("y",rotation[1]) @ matrix("z",rotation[2])
    vertices = []
    for element in elements:
        xyz = np.array(tuple(product(*zip(element["from"],element["to"]))))
        pose = element.get("rotation")
        if pose:
            centre = np.array(pose["origin"])
            xyz = (xyz-centre) @ matrix(pose["axis"],pose["angle"]).T+centre
        vertices.append((xyz-8) @ full.T)
    bounds = np.concatenate(vertices)
    low,high = bounds.min(axis=0),bounds.max(axis=0)
    zoom = span/max((high-low)[:2])
    translation = -(low+high)*.5*zoom
    translation[2] = -high[2]*zoom-1.7 if frame else 0
    return {"rotation":rotation,"translation":[round(float(t),6) for t in translation],
            "scale":[round(float(zoom),6)]*3}


def check_recess():
    def first_hit(start, direction):
        hits = []
        for index, (name, lower, upper, _) in enumerate(elements):
            if index in rotations:
                continue
            start_in_box, enter, leave = True, 0.0, math.inf
            for coordinate, slope, lo, hi in zip(start, direction, lower, upper):
                if abs(slope) < 1e-12:
                    if not lo <= coordinate <= hi:
                        start_in_box = False
                        break
                    continue
                ta, tb = (lo-coordinate)/slope, (hi-coordinate)/slope
                enter, leave = max(enter,min(ta,tb)), min(leave,max(ta,tb))
            if start_in_box and enter < leave:
                hits.append((enter, name))
        return min(hits)

    on_axis = first_hit((MOUNT_X, MOUNT_Y+.02, 3.0), (0,0,1))
    assert on_axis[1] == "CMOS filter stack" and math.isclose(on_axis[0]+3, SENSOR_FACE)
    glancing = first_hit((MOUNT_X-2.92, MOUNT_Y+.02, RING_FACE-0.05), (2.92/(SENSOR_FACE-RING_FACE),0,1))
    assert glancing[1] == "Silver bayonet flange", glancing
    terrace_probes = [
        ((MOUNT_X, 5.00, 6.30), "Chamber cast shelf"),
        ((MOUNT_X, 5.15, 6.30), "First recessed rectangular step"),
        ((MOUNT_X, 5.31, 6.30), "Second recessed rectangular step"),
        ((MOUNT_X, 5.43, 6.30), "Deepest sensor seat"),
    ]
    depths = []
    for start, expected in terrace_probes:
        depth, name = first_hit(start, (0,0,1))
        assert name == expected, (name,expected)
        depths.append(depth)
    assert depths == sorted(set(depths)) and math.isclose(SENSOR_FACE-RING_FACE, 1.63)
    print("Checked four successive recessed depths, glass clearance and glancing occlusion")


def write_json(path, value):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(value, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def face_json(faces, scale, texture):
    return {side: {"uv": [round(value * scale, 6) for value in uv], "texture": texture}
            for side, uv in faces.items()}


def game_faces(name, faces, texture):
    result = face_json(faces,16/ATLAS_SIZE,texture)
    if name == "LCD face glass":
        result["south"] = {"uv":[0,0,16,16],"texture":"#screen"}
    return result


def export_files():
    model = {"gui_light": "front", "textures": {"atlas": "physical_camera:item/nikon_z8",
             "screen": "physical_camera:item/nikon_z8_lcd",
             "particle": "physical_camera:item/nikon_z8"}, "display": DISPLAY,
             "elements": [{"from": a, "to": b, "faces": game_faces(name,faces,"#atlas"),
                           **({"rotation": rotations[i]} if i in rotations else {})}
                          for i, (name, a, b, faces) in enumerate(elements)]}
    model["display"] = DISPLAY | {"fixed":fit_display(model["elements"],[0,0,0],18.4,frame=True)}
    write_json(ASSETS / "models/item/nikon_z8.json", model)
    write_json(ASSETS / "items/nikon_z8.json", {"model": {"type": "minecraft:model",
               "model": "physical_camera:item/nikon_z8"}})
    texture = ASSETS / "textures/item/nikon_z8.png"
    texture.parent.mkdir(parents=True, exist_ok=True)
    game_texture = atlas.resize((TEXTURE_SIZE,TEXTURE_SIZE), Image.Resampling.NEAREST)
    game_texture.save(texture)
    atlas.crop(P["screen"]).resize((64,64),Image.Resampling.NEAREST).save(
        ASSETS / "textures/item/nikon_z8_lcd.png")

    stream = io.BytesIO()
    game_texture.save(stream, format="PNG")
    encoded = base64.b64encode(stream.getvalue()).decode("ascii")
    cubes = [{"name": name, "type": "cube", "box_uv": False, "from": a, "to": b, "origin": [8, 8, 8],
              "uv_offset": [0, 0], "faces": face_json(faces, TEXTURE_SIZE / ATLAS_SIZE, 0),
              **({"origin": rotations[index]["origin"], "rotation": [rotations[index]["angle"], 0, 0]}
                 if index in rotations else {}),
              "uuid": str(uuid.uuid5(uuid.NAMESPACE_URL, f"physical-camera/z8/cube/{index}"))}
             for index, (name, a, b, faces) in enumerate(elements)]
    groups = {}
    for cube in cubes:
        part = cube["name"]
        if any(word in part.lower() for word in ("mount","flange","bayonet","cmos","chamber","throat","sensor",
                                                 "contact rail","lens contact","alignment","recessed rectangular",
                                                 "side spring")):
            group = "Lens mount and sensor"
        elif any(word in part.lower() for word in ("grip", "shutter", "front dial", "power switch", "record",
                                                   "compensation")):
            group = "Grip and shutter controls"
        elif any(word in part.lower() for word in ("viewfinder", "eyecup", "evf", "diopter",
                                                   "hot shoe", "sloped front")):
            group = "Viewfinder housing"
        elif any(word in part for word in ("LCD tilting", "LCD face", "LCD hinge", "Rear selector", "Rear dial",
                                           "Rear thumb", "bezel", "control")):
            group = "Screens and controls"
        else:
            group = "Chassis and hardware"
        groups.setdefault(group, []).append(cube["uuid"])
    outliner = [{"name": name, "origin":[8,8,8], "isOpen":False,
                 "uuid":str(uuid.uuid5(uuid.NAMESPACE_URL,f"physical-camera/z8/group/{name}")),
                 "children":ids} for name, ids in groups.items()]
    write_json(EXPORT / "nikon-z8.bbmodel", {"meta": {"format_version": "4.10", "model_format": "java_block",
               "box_uv": False}, "name": "Nikon Z 8", "resolution": {"width": TEXTURE_SIZE, "height": TEXTURE_SIZE},
               "front_gui_light": True, "display": model["display"], "elements": cubes,
               "outliner": outliner, "textures": [{"name": "nikon_z8.png",
               "id": "0", "path": "nikon_z8.png", "width": TEXTURE_SIZE, "height": TEXTURE_SIZE,
               "uv_width": TEXTURE_SIZE, "uv_height": TEXTURE_SIZE, "internal": True, "saved": True,
               "uuid": str(uuid.uuid5(uuid.NAMESPACE_URL, "physical-camera/z8/texture")),
               "source": "data:image/png;base64," + encoded}]})


NORMALS = dict(zip(FACES, [(0, 0, -1), (0, 0, 1), (-1, 0, 0), (1, 0, 0), (0, 1, 0), (0, -1, 0)]))
LIGHT = dict(zip(FACES, [.96, .88, .78, .81, 1.16, .67]))


def corners(a, b, face):
    x, y, z = a
    X, Y, Z = b
    return np.array({
        "north": [(X, Y, z), (x, Y, z), (X, y, z)],
        "south": [(x, Y, Z), (X, Y, Z), (x, y, Z)],
        "west": [(x, Y, z), (x, Y, Z), (x, y, z)],
        "east": [(X, Y, Z), (X, Y, z), (X, y, Z)],
        "up": [(x, Y, z), (X, Y, z), (x, Y, Z)],
        "down": [(x, y, Z), (X, y, Z), (x, y, z)],
    }[face])


def render(view, width, height, scale, background, centre=(7.95, 8.1, 7.8), *,
           parts=None, poses=None, textures=None):
    forward = np.array(view, dtype=float)
    forward /= np.linalg.norm(forward)
    right = np.cross((0, 1, 0), forward)
    right /= np.linalg.norm(right)
    up = np.cross(forward, right)
    basis = np.stack((right * scale, -up * scale, forward), axis=1)
    centre = np.array(centre)
    pixels = np.empty((height, width, 3), dtype=np.uint8)
    pixels[:] = background
    depths = np.full((height, width), -np.inf)
    if textures is None:
        pixel_atlas = atlas.resize((TEXTURE_SIZE,TEXTURE_SIZE), Image.Resampling.NEAREST)
        textures = [(0, pixel_atlas.resize(atlas.size, Image.Resampling.NEAREST))]
    atlases = [(start, np.asarray(image.convert("RGBA"))) for start, image in textures]
    if parts is None:
        parts, poses = elements, rotations
    if poses is None:
        poses = {}

    overlays = []
    for index, (_, a, b, faces) in enumerate(parts):
        texels = next(texels for offset,texels in reversed(atlases) if index >= offset)
        matrix = np.eye(3)
        origin = np.zeros(3)
        if index in poses:
            transform = poses[index]
            origin = np.array(transform["origin"])
            angle = math.radians(transform["angle"])
            c, s = math.cos(angle), math.sin(angle)
            matrix = np.array({
                "x": [(1,0,0), (0,c,s), (0,-s,c)],
                "y": [(c,0,-s), (0,1,0), (s,0,c)],
                "z": [(c,s,0), (-s,c,0), (0,0,1)],
            }[transform["axis"]])
        for face, uv in faces.items():
            if np.dot(np.asarray(NORMALS[face]) @ matrix, forward) <= 1e-8:
                continue
            surface = (corners(a, b, face) - origin) @ matrix + origin
            v = (surface - centre) @ basis + (width / 2, height / 2, 0)
            p, s, t = v[0], v[1] - v[0], v[2] - v[0]
            shape = np.array((p, p+s, p+t, p+s+t))
            left, top = np.maximum(np.floor(shape[:, :2].min(axis=0)).astype(int), 0)
            right_edge, bottom = np.minimum(np.ceil(shape[:, :2].max(axis=0)).astype(int), (width, height))
            if left >= right_edge or top >= bottom:
                continue
            xx, yy = np.meshgrid(np.arange(left, right_edge) + .5, np.arange(top, bottom) + .5)
            transform = np.linalg.inv(np.stack([s[:2], t[:2]], axis=1))
            st = (np.stack((xx, yy), axis=2) - p[:2]) @ transform.T
            i, j = st[:, :, 0], st[:, :, 1]
            depth = p[2] + i*s[2] + j*t[2]
            window = depths[top:bottom, left:right_edge]
            mask = (i >= 0) & (i < 1) & (j >= 0) & (j < 1) & (depth > window)
            u0, v0, u1, v1 = uv
            u = (u0 + i[mask] * (u1 - u0)).astype(int).clip(0,texels.shape[1]-1)
            w = (v0 + j[mask] * (v1 - v0)).astype(int).clip(0,texels.shape[0]-1)
            samples = texels[w,u]
            color = np.clip(samples[:,:3] * LIGHT[face] * 1.14, 0, 255)
            target = pixels[top:bottom,left:right_edge]
            opaque = samples[:,3] == 255
            if opaque.all():
                window[mask] = depth[mask]
                target[mask] = color
                continue
            ys,xs = np.nonzero(mask)
            window[ys[opaque],xs[opaque]] = depth[mask][opaque]
            target[ys[opaque],xs[opaque]] = color[opaque]
            blend = (samples[:,3] > 0) & ~opaque
            if blend.any():
                overlays.append((ys[blend]+top,xs[blend]+left,depth[mask][blend],
                                 color[blend],samples[blend,3:4]/255))
    for ys,xs,depth,color,alpha in sorted(overlays,key=lambda face: face[2].mean()):
        mask = depth > depths[ys,xs]
        ys,xs = ys[mask],xs[mask]
        pixels[ys,xs] = color[mask]*alpha[mask] + pixels[ys,xs]*(1-alpha[mask])
    return Image.fromarray(pixels)


def preview():
    color = (35, 43, 55)
    board = Image.new("RGB", (1280, 1155), "#141a24")
    d = ImageDraw.Draw(board)
    font_path = "C:/Windows/Fonts/arial.ttf"
    title = ImageFont.truetype("C:/Windows/Fonts/arialbd.ttf", 43)
    label = ImageFont.truetype(font_path, 19)
    d.text((36, 23), "Nikon Z 8", font=title, fill="#f2f5fa")
    d.text((37, 76), "Minecraft Java item model", font=label, fill="#9eaec2")
    views = [
        ("Front", (0, 0, -1), 21, (7.95, 8.1, 7.8)),
        ("Front 3/4", (.46, .28, -1), 21, (7.95, 8.1, 7.8)),
        ("Rear", (0, 0, 1), 21, (7.95, 8.1, 7.8)),
        ("Recessed CMOS and mount", (-.62, -.14, -1), 32, (6.56, 6.69, 6.25)),
        ("Side profile", (-1,0,0), 21, (7.95, 8.1, 7.8)),
        ("Top controls", (.07, 1, -.52), 22, (7.95, 8.1, 7.8)),
    ]
    for index, (name, direction, scale, centre) in enumerate(views):
        x, y = 36 + (index % 2) * 613, 117 + (index // 2) * 336
        d.rectangle((x,y,x+594,y+314), fill=color)
        board.paste(render(direction, 595, 280, scale, color, centre), (x, y+35))
        d.text((x + 15, y + 8), name, font=label, fill="#d5dee9")
    d.text((37, 1124), "Model preview   /   recessed sensor and 128 x 128 pixel texture atlas",
           font=label, fill="#9eaec2")
    board.save(EXPORT / "nikon-z8-preview.png")
    render((-.41,.30,-1), 710, 600, 74, color, (6.47,6.69,6.20)).save(
        EXPORT / "nikon-z8-mount-detail.png")


if __name__ == "__main__":
    check_recess()
    export_files()
    preview()
    print(f"{len(elements)} cuboids exported")
