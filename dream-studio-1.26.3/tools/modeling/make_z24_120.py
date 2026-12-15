import argparse
import base64
import io
import math
import uuid

import numpy as np
from PIL import Image, ImageDraw, ImageFont
import make_assembly_diagram as diagram
import make_z8 as body
import voxel_profile


OUTPUT = body.EXPORT_ROOT / "nikon-z24-120"
ASSETS = body.ASSETS
CX, CY = body.MOUNT_X, body.MOUNT_Y
FRONT = -6.26
REAR = body.RING_FACE+.32
EXTENSION = 4.90
ATLAS = Image.new("RGB", (128, 128), "#222429")
GLASS_ATLAS = Image.new("RGBA", (32, 32), (79,136,151,30))
COATING = "Front glass coating"
GRID = .125
GLASS_GRID = GRID*2
GLASS_UV = (0,0,32,32)
GLASS_EDGE_UV = (15,15,17,17)
PALETTE = {}


def swatch(key, color):
    index = len(PALETTE)
    x, y = (index % 16) * 8, (index // 16) * 8
    ATLAS.paste(color, (x, y, x+8, y+8))
    PALETTE[key] = x+2, y+2, x+6, y+6


for material, color in {
    "barrel": "#35383d", "collar": "#45494f", "edge": "#26282d",
    "bevel": "#52555a", "matte": "#1e2127", "black": "#15181d",
    "tube": "#2b2f34", "tube_inner": "#25292e", "tube_lip": "#3b3f44",
    "metal": "#adb1b4", "metal_dark": "#686b70", "metal_face": "#c5c9ca",
    "gold": "#c4a260", "white": "#bec4c8", "switch": "#53565b",
    "badge_dark": "#777e87", "badge_silver": "#c5c8ce", "badge_light": "#e0e3e7",
}.items():
    swatch(material, color)
for shade,color in body.MOSAIC_COLORS.items():
    swatch(shade,color)


def tile(bounds, function):
    x0,y0,x1,y1 = bounds
    for y in range(y0,y1):
        for x in range(x0,x1):
            ATLAS.putpixel((x,y),function((x-x0+.5)/(x1-x0),(y-y0+.5)/(y1-y0),x-x0,y-y0))
    return bounds


# One circumferential pattern repeated in mirrored octants. Use a square cell
# for each exposed surface pixel, with no independent wall noise or geometry.
RIBS = {"focus":72,"zoom":64,"control":48}
for kind, shades in {"focus":(33,43,52),"zoom":(32,40,49),"control":(30,38,47)}.items():
    for level,value in enumerate(shades):
        swatch(f"{kind}{level}",(value,value+2,value+5))


def rib_colour(kind, u, v):
    if kind in ("fn_front","fn_base"):
        tooth = math.atan2(v,u) * RIBS[kind] / math.tau
        base = int(abs(tooth-round(tooth)) < .34)
        raised = kind == "fn_front" and round(tooth)%4 != 3 and abs(tooth-round(tooth)) < .22
        return PALETTE[f"{kind}{base+int(raised)}"]
    inner,outer = sorted((abs(u),abs(v)))
    angle = math.atan2(inner,outer)
    wave = math.cos(RIBS[kind]*angle)
    return PALETTE[f"{kind}{int(wave > -.33)+int(wave > .45)}"]


def shell_half(radius, ordinate, step=GRID):
    row = math.floor(ordinate/step)
    return voxel_profile.half_width(radius,row,step)*step


def glass(u, v, rear=False):
    x, y = u*2-1, v*2-1
    radius = math.hypot(x,y)
    upper = math.exp(-(((x+.31)/.60)**2+((y+.46)/.21)**2))
    lower = math.exp(-(((x-.42)/.31)**2+((y-.34)/.47)**2))
    middle = math.exp(-((radius-.45)/.10)**2)
    if rear:
        raw = (16+18*upper+16*middle,21+26*upper+16*middle,30+54*upper+18*middle)
    else:
        raw = (15+66*upper+11*lower+13*middle,21+34*upper+36*lower+12*middle,
               24+46*upper+27*lower+10*middle)
    return tuple(round(c/4)*4 for c in raw)


FRONT_GLASS = tile((3,78,48,123), lambda u,v,x,y: glass(u,v))
REAR_GLASS = tile((53,83,88,118), lambda u,v,x,y: glass(u,v,True))
FRONT_DARK_RING = tile((99,76,126,103), lambda u,v,x,y: (
    int(39 + 14*(1-v)), int(42 + 14*(1-v)), int(46 + 14*(1-v))))


def coating_pixel(x,y):
    u,v = (x-15.5)/16,(y-15.5)/16
    arc = math.exp(-((math.hypot(u,v)-.79)/.09)**2 - ((u+.35)/.45)**2) if v < 0 else 0
    return (91,143,161,22+round(44*arc))


for y in range(GLASS_ATLAS.height):
    for x in range(GLASS_ATLAS.width):
        GLASS_ATLAS.putpixel((x,y),coating_pixel(x,y))


def bounds(minimum, maximum):
    return all(-16 <= v < w <= 32 for v,w in zip(minimum, maximum))


def box(parts,name,a,b,material,faces=None):
    if not bounds(a,b):
        raise ValueError((name,a,b))
    default = PALETTE[material]
    actual = {} if faces is None else faces
    parts.append((name,tuple(round(v,6) for v in a),tuple(round(v,6) for v in b),
                  {side:actual.get(side,default) for side in body.FACES if actual.get(side,default) is not None}))


def extrude(parts, name, z0, z1, radius, material, *, bore=0, ribs=None,
            end_tile=None, front=True, rear=True, west_flat=None, top_cut=None,
            front_rows=None, rear_rows=None, radial=True, texture_radius=None, step=GRID):
    """Extrude a circle or annulus with precisely shared cell boundaries."""
    mapping = texture_radius or radius
    flat = GLASS_EDGE_UV if name == COATING else PALETTE[material]
    for a,b,lo,hi,exposed in voxel_profile.boundary(
            radius,bore,step,west_flat,top_cut,exact=not radial,
            front_rows=front_rows,rear_rows=rear_rows,pixel_sides=bool(ribs)):
        faces = {}
        if front and exposed["north"]:
            faces["north"] = flat
        if rear and exposed["south"]:
            faces["south"] = flat
        if faces and end_tile:
            u0,u1 = max(0,.5-b/(2*mapping)),min(1,.5-a/(2*mapping))
            v0,v1 = max(0,.5-hi/(2*mapping)),min(1,.5-lo/(2*mapping))
            if "north" in faces:
                faces["north"] = body.crop(end_tile,u0,v0,u1,v1)
            if "south" in faces:
                faces["south"] = body.crop(end_tile,1-u1,v0,1-u0,v1)
        if radial:
            for side, u, v in (("west",a,(lo+hi)/2),("east",b,(lo+hi)/2),
                                ("down",(a+b)/2,lo),("up",(a+b)/2,hi)):
                if exposed[side]:
                    faces[side] = rib_colour(ribs,u,v) if ribs else flat
        if faces:
            box(parts,name,(CX+a,CY+lo,z0),(CX+b,CY+hi,z1),material,
                {side:faces.get(side) for side in body.FACES})


def solid_barrel(parts, spans, *, step=GRID):
    """Fuse axial sections and retain only the exposed shell at each junction."""
    for i,(name,z0,z1,radius,material,ribs,west_flat,*cut) in enumerate(spans):
        before = spans[i-1] if i else None
        after = spans[i+1] if i+1 < len(spans) else None
        def end_profile(span):
            return voxel_profile.rows(span[3],0,step,span[6],span[7] if len(span) > 7 else None)
        extrude(parts,name,z0,z1,radius,material,ribs=ribs,west_flat=west_flat,
                top_cut=cut[0] if cut else None,
                front_rows=end_profile(before) if before and before[2] == z0 else None,
                rear_rows=end_profile(after) if after and after[1] == z1 else None,step=step)


def glass_riser(parts, radius, start, end, *, inward=False, step=GLASS_GRID):
    if start == end:
        return
    z0,z1 = sorted((start,end))
    for a,b,lo,hi,exposed in voxel_profile.boundary(radius,0,step):
        for side,axis,coordinate in (("west",0,a),("east",0,b),("down",1,lo),("up",1,hi)):
            if not exposed[side]:
                continue
            sign = -1 if side in ("west","down") else 1
            face = side
            if inward:
                sign = -sign
                face = {"west":"east","east":"west","down":"up","up":"down"}[side]
            lower,upper = [a,lo],[b,hi]
            lower[axis],upper[axis] = ((coordinate-step,coordinate) if sign > 0
                                       else (coordinate,coordinate+step))
            box(parts,COATING,(CX+lower[0],CY+lower[1],z0),(CX+upper[0],CY+upper[1],z1),
                "black",{key:GLASS_EDGE_UV if key==face else None for key in body.FACES})


def radial_control(parts, poses, name, z, azimuth, inward, outward, radius, material, *, knurled=False):
    """Build a centred YZ disc, then rotate its whole lattice onto the barrel."""
    step = GRID/2 if radius < .75 else GRID
    origin = [CX,CY,z]
    rotation = {"origin":origin,"axis":"z","angle":azimuth-180}
    for a,b,lo,hi,exposed in voxel_profile.boundary(radius,0,step,pixel_sides=knurled):
        faces = dict.fromkeys(body.FACES)
        for local,world,u,v in (("west","down",a,(lo+hi)/2),("east","up",b,(lo+hi)/2),
                                ("down","north",(a+b)/2,lo),("up","south",(a+b)/2,hi)):
            if exposed[local]:
                faces[world] = rib_colour("control",u,v) if knurled else PALETTE[material]
        if any(faces.values()):
            poses[len(parts)] = rotation
            box(parts,name,(CX-(outward-step),CY+a,z+lo),(CX-inward,CY+b,z+hi),material,faces)
    # Bevel is a second, concentric disc; the first disc's uncovered ring remains visible.
    rim = radius-step*.65
    cap_rows = voxel_profile.rows(rim,0,step)
    for a,b,lo,hi,exposed in voxel_profile.boundary(radius,0,step,front_rows=cap_rows):
        if exposed["north"]:
            poses[len(parts)] = rotation
            box(parts,name,(CX-(outward-step),CY+a,z+lo),(CX-(outward-step)+.006,CY+b,z+hi),
                material,{side:PALETTE[material] if side == "west" else None for side in body.FACES})
    for a,b,lo,hi,exposed in voxel_profile.boundary(rim,0,step):
        facing = {"north":False,"south":False,"west":True,"east":False,
                  "down":exposed["west"],"up":exposed["east"]}
        facing["north"],facing["south"] = exposed["down"],exposed["up"]
        poses[len(parts)] = rotation
        box(parts,name,(CX-outward,CY+a,z+lo),(CX-outward+step,CY+b,z+hi),material,
            {side:PALETTE[material] if facing[side] else None for side in body.FACES})


def front_element(parts, z, radius, trace, *, depth_scale=1, glass_grid=GLASS_GRID):
    half,front_edge,front_centre,rear_edge,rear_centre,_ = trace
    scale = depth_scale*radius/half
    # Keep the rearmost glass surface ahead of the opaque coating artwork.
    max_sag = scale*max(abs(front_edge-front_centre),abs(rear_edge-rear_centre))
    layer = GRID if max_sag >= .5 else GRID/2
    edge_z = z-.035-max(0,round((rear_centre-rear_edge)*scale/layer))*layer
    tiers = max(2,round(max_sag/layer)+1)
    depths = []
    for k in range(tiers):
        fraction = k/(tiers-1)
        def position(edge, centre):
            axial = centre+(edge-centre)*fraction
            return edge_z+round((axial-rear_edge)*scale/layer)*layer
        depths.append((position(front_edge,front_centre),position(rear_edge,rear_centre)))
    radii = [0]+[radius*math.sqrt(1-(1-(i+.5)/(tiers-1))**(1/.64))
                 for i in range(tiers-1)]+[radius]
    for i,((start,end),inner,outer) in enumerate(zip(depths,radii,radii[1:])):
        assert start < end < z
        extrude(parts,COATING,start,end,outer,"black",bore=inner,radial=False,end_tile=GLASS_UV,
                texture_radius=radius,step=glass_grid)
        if i:
            old_start,old_end = depths[i-1]
            assert max(start,old_start) < min(end,old_end)
            glass_riser(parts,inner,old_start,start,inward=start < old_start,step=glass_grid)
            glass_riser(parts,inner,old_end,end,inward=end > old_end,step=glass_grid)
    glass_riser(parts,radius,*depths[-1],step=glass_grid)
    extrude(parts,"Front glass backing texture",z,z+.10,radius,"black",end_tile=FRONT_GLASS)


def game_faces(name, faces):
    if name == COATING:
        return body.face_json(faces,16/GLASS_ATLAS.width,"#glass")
    return body.face_json(faces,16/ATLAS.width,"#lens")


def preview_assets(parts):
    texture = Image.new("RGBA",(ATLAS.width+GLASS_ATLAS.width,ATLAS.height))
    texture.paste(ATLAS,(0,0))
    texture.paste(GLASS_ATLAS,(ATLAS.width,0))
    parts = [(name,a,b,{side:(u+ATLAS.width,v,U+ATLAS.width,V) for side,(u,v,U,V) in faces.items()})
             if name == COATING else (name,a,b,faces) for name,a,b,faces in parts]
    return parts,texture


LENS_GLYPHS = {
    "A": (".#.","#.#","###","#.#","#.#"), "B": ("##.","#.#","##.","#.#","##."),
    "C": (".##","#..","#..","#..",".##"), "D": ("##.","#.#","#.#","#.#","##."),
    "E": ("###","#..","##.","#..","###"), "F": ("###","#..","##.","#..","#.."),
    "I": ("#","#","#","#","#"), "J": ("..#","..#","..#","#.#",".#."),
    "K": ("#.#","#.#","##.","#.#","#.#"), "L": ("#..","#..","#..","#..","###"),
    "M": ("#...#","##.##","#.#.#","#...#","#...#"), "N": ("#..#","##.#","#.##","#..#","#..#"),
    "O": ("###","#.#","#.#","#.#","###"), "P": ("##.","#.#","##.","#..","#.."),
    "R": ("##.","#.#","##.","#.#","#.#"), "S": (".##","#..",".#.","..#","##."),
    "T": ("###",".#.",".#.",".#.",".#."), "U": ("#.#","#.#","#.#","#.#","###"),
    "V": ("#.#","#.#","#.#","#.#",".#."), "Y": ("#.#","#.#",".#.",".#.",".#."),
    "Z": ("###","..#",".#.","#..","###"),
    "0": ("###","#.#","#.#","#.#","###"), "1": (".#.","##.",".#.",".#.","###"),
    "2": ("##.","..#",".#.","#..","###"), "3": ("##.","..#",".##","..#","##."),
    "4": ("#.#","#.#","###","..#","..#"), "5": ("###","#..","##.","..#","##."),
    "6": (".##","#..","###","#.#","###"), "7": ("###","..#",".#.",".#.",".#."),
    "8": ("###","#.#","###","#.#","###"), "9": ("###","#.#","###","..#","##."),
    "i": ("#",".","#","#","#"), "k": ("#..","#..","#.#","##.","#.#"),
    "o": ("...","...","###","#.#","###"), "n": ("...","...","##.","#.#","#.#"),
    "m": (".....",".....","##.#.","#.#.#","#.#.#"), "x": ("...","#.#",".#.","#.#","..."),
    "-": ("..","..","##","..",".."), ".": (".",".",".",".","#"),
    ":": (".","#",".","#","."), "/": ("..#","..#",".#.","#..","#.."),
    "∞": (".....",".#.#.","#.#.#",".#.#.","....."), " ": ("..",)*5,
}


def lens_pixels(label):
    pixels = []
    cursor = 0
    for character in label.replace("–", "-"):
        glyph = LENS_GLYPHS.get(character) or LENS_GLYPHS[character.upper()]
        pixels.extend((cursor+column,row,"3" if row < 3 else "2")
                      for row,line in enumerate(glyph) for column,value in enumerate(line) if value == "#")
        cursor += len(glyph[0])+1
    return cursor-1,pixels


def curved_top_text(parts, name, z, radius, width, height, label, *, step=GRID):
    span,pixels = lens_pixels(label)
    unit = width/span
    for column,row,tone in pixels:
        left = (column-span/2)*unit
        right = left+unit
        cuts = [left,*(i*step for i in range(math.floor(left/step)+1,math.ceil(right/step))),right]
        axial = z-row*height/5
        for lo,hi in zip(cuts,cuts[1:]):
            if hi-lo < 1e-6:
                continue
            y = CY+shell_half(radius,(lo+hi)/2,step)
            box(parts,name,(CX+lo,y,axial-height/5),(CX+hi,y+.008,axial),tone,
                dict.fromkeys(body.FACES) | {"up":PALETTE[tone]})


def inscription(parts, name, face, surface, u, v, width, label):
    span,pixels = lens_pixels(label)
    size = width/span
    for column,row,tone in pixels:
        a,b = u+column*size,v-row*size
        if face == "west":
            low,high = (surface-.006,b-size,a),(surface,b,a+size)
        else:
            low,high = (a,surface,b-size),(a+size,surface+.006,b)
        box(parts,name,low,high,tone,{side:PALETTE[tone] if side==face else None for side in body.FACES})


def side_inscription(parts, name, radius, z, top, width, label, *, circumferential=False, color=None):
    span,pixels = lens_pixels(label)
    unit = width/span
    for column,row,tone in pixels:
        tone = color or tone
        along,around = (row,column) if circumferential else (column,row)
        hi = top-around*unit
        lo = hi-unit
        bands = [lo,*(i*GRID for i in range(math.floor(lo/GRID)+1,math.ceil(hi/GRID))),hi]
        for a,b in zip(bands,bands[1:]):
            if b-a < 1e-6:
                continue
            surface = CX-shell_half(radius,(a+b)/2)
            start = z+along*unit
            box(parts,name,(surface-.006,CY+a,start),(surface,CY+b,start+unit),tone,
                {side:PALETTE[tone] if side=="west" else None for side in body.FACES})


S_BADGE = (
    ".........######............", ".....###############.......", "....###################....",
    "...######.........####.....", "..######...................", "..######...................",
    "...#####...................", "....#######................", ".....#########.............",
    "........#########..........", "...........#########.......", "..............########.....",
    ".................######....", "..................######...", "..................######...",
    "....#.............######...", "...#####.........######....", "..####################.....",
    ".....################......", "..........######...........",
)


def s_badge(parts, panel, y,z,size):
    surface = CX+panel[2]
    for row,line in enumerate(S_BADGE):
        tone = "3" if row < 6 else "2" if row < 18 else "1"
        top = CY+y-row*size
        starts = [i for i,c in enumerate(line) if c == "#" and (i == 0 or line[i-1] == ".")]
        ends = [i+1 for i,c in enumerate(line) if c == "#" and (i == len(line)-1 or line[i+1] == ".")]
        for start,end in zip(starts,ends):
            box(parts,"Silver S-line badge",(surface-.006,top-size,z+start*size),
                (surface,top,z+end*size),tone,{side:PALETTE[tone] if side=="west" else None for side in body.FACES})


def s_line_plate(parts, surface, y, z, *, readable=False):
    """Recessed NIKKOR/S plaque shared by the Z 14–24 and 58 Noct."""
    box(parts,"NIKKOR S badge plate",(surface-.020,y-.31,z-.565),
        (surface,y+.31,z+.565),"edge")
    inset = surface-.025
    box(parts,"NIKKOR S badge inset",(inset,y-.27,z-.515),
        (surface-.020,y+.27,z+.515),"black",dict.fromkeys(body.FACES) | {"west":PALETTE["black"]})
    columns,pixels = (lens_pixels if readable else body.mosaic_pixels)("NIKKOR")
    pixel = .86/columns
    for column,row,tone in pixels:
        start = z+.005+(column-columns/2)*pixel
        bottom = y+.10+((1.5 if readable else .5)-row)*pixel
        box(parts,"NIKKOR engraving",(inset-.008,bottom,start),
            (inset,bottom+pixel,start+pixel),tone,dict.fromkeys(body.FACES) | {"west":PALETTE[tone]})
    s_badge(parts,(0,0,inset-CX),y-CY-.01,z-.142,.0105)


BADGE_PANEL = (-.50,.75,-3.50)


def controls(parts, rotations):
    # The controls sit on the same quadrant. From the marked side, the L-Fn
    # centre is about half a barrel radius above the axis in the reference.
    for name, radius, inset, outward, colour in (
            ("L-Fn rounded bezel",.56,3.43,3.69,"edge"),
            ("L-Fn button",.38,3.62,3.75,"switch")):
        radial_control(parts,rotations,name,1.56,154,inset,outward,radius,colour)

    s_badge(parts,BADGE_PANEL,.33,1.07,.039)
    inscription(parts,"Side NIKKOR mosaic","west",CX+BADGE_PANEL[2],1.19,CY+.60,.75,"NIKKOR")
    side_inscription(parts,"L-Fn mosaic",3.55,1.27,2.35,.57,"L-Fn")
    curved_top_text(parts,"Lens name",4.66,3.51,.86,.12,"NIKKOR")
    curved_top_text(parts,"Lens designation",4.39,3.51,1.55,.13,"24-120/4 S")
    for x,label in zip((CX-.56,CX-.20,CX+.20),("35","28","24")):
        inscription(parts,"Focal length mosaic","up",CY+3.875,x,.37,.24,label)
    for height,label in zip((2.80,2.14,1.60,.97),("50","70","85","120")):
        side_inscription(parts,"Focal length mosaic",3.87,.20,height,.35,label,circumferential=True)

    x,y = CX-3.23,CY+1.10
    tilted_switch = {"origin":[x,y,4.37],"axis":"z","angle":-22.5}
    rotations[len(parts)] = tilted_switch
    box(parts,"Focus switch recess",(x-.09,y-.28,3.85),(x+.10,y+.28,4.90),"black")
    rotations[len(parts)] = tilted_switch
    box(parts,"Focus switch tab",(x-.16,y-.20,4.23),(x-.085,y+.20,4.76),"switch")
    rotations[len(parts)] = tilted_switch
    box(parts,"Switch index",(x-.169,y-.14,4.43),(x-.158,y+.14,4.51),"white")
    side_inscription(parts,"AF mode mosaic",3.49,3.98,1.58,.14,"A")
    side_inscription(parts,"MF mode mosaic",3.49,4.66,1.58,.17,"M")
    box(parts,"Zoom index",(CX-.055,CY+3.625,1.04),(CX+.055,CY+3.64,1.24),"white")
    box(parts,"Mount alignment dot",(CX-.07,CY+3.5,4.65),(CX+.07,CY+3.52,4.79),"white")


def make_lens(extension=0.0, outer_travel=None):
    """Build a zoom pose with a fixed mount and independently specified travel for each stage."""
    parts = []
    rotations = {}
    if outer_travel is None:
        outer_travel = extension * .64
    if not 0 <= outer_travel <= extension <= 7:
        raise ValueError("Require 0 <= outer travel <= total extension <= 7.")
    front = FRONT - extension
    # Axial breakpoints follow the broad zoom band and the narrower front focus band
    # in the supplied side view. Both rings stay on the stationary outer barrel.
    profile = [
        (-4.96,-4.70,3.98,"edge"), (-4.70,-3.48,4.055,"barrel","focus"),
        (-3.48,-3.03,4.03,"barrel"), (-3.03,-2.53,3.94,"bevel"),
        (-2.53,.40,3.94,"barrel","zoom"),
        (.40,.77,3.89,"collar"), (.77,.95,3.79,"bevel"),
        (.95,2.77,3.60,"barrel"), (2.77,2.84,3.58,"edge"),
        (2.84,3.37,3.63,"barrel","control"), (3.37,3.54,3.56,"bevel"),
        (3.54,3.64,3.52,"edge"), (3.64,5.44,3.51,"barrel"),
    ]
    sequence = ["Front focus ring", "Wide zoom ring", "Rear control ring"]
    names = dict(zip(("focus","zoom","control"),sequence))
    spans = []
    for z0,z1,r,material,*rib in profile:
        pattern = rib[0] if rib else None
        part = names[pattern] if pattern else "Fixed barrel"
        spans.append((part,z0,z1,r,material,pattern,BADGE_PANEL if z0==.95 else None))
    solid_barrel(parts,spans)
    if extension:
        outer_z = -5.02-outer_travel
        extrude(parts,"Outer extension barrel",outer_z,-4.94,3.40,"tube")
        extrude(parts,"Outer extension lip",outer_z-.10,outer_z,3.43,"tube_lip")
        if front+1.39 < outer_z+.05:
            extrude(parts,"Inner extension barrel",front+1.39,outer_z+.05,3.15,"tube_inner")
    extrude(parts,"Front head seat",front+.82,front+1.17,3.81,"matte",bore=3.30)
    extrude(parts,"Hood bayonet land",front+.25,front+.87,4.15,"barrel",bore=3.42)
    extrude(parts,"Front protective rim",front,front+.24,4.18,"edge",bore=3.84)
    extrude(parts,"Hood lug seat",front+.64,front+.88,4.20,"barrel",bore=3.70)
    curved_top_text(parts,"Front legend",front+.86,4.20,3.40,.14,"NIKKOR Z 24-120mm 1:4 S")
    extrude(parts,"Front filter rim",front+.23,front+.48,3.81,"collar",bore=3.34,end_tile=FRONT_DARK_RING)
    for offset,radius in [(.48,3.40),(.57,3.28),(.65,3.16)]:
        extrude(parts,"Recessed filter thread",front+offset,front+offset+.09,radius,"edge",
                bore=radius-.16)
    extrude(parts,"Front glass outer seat",front+.50,front+1.31,3.14,"black",bore=2.78)
    front_element(parts,front+1.21,2.80,diagram.ELEMENTS[0],depth_scale=.86)
    extrude(parts,"Front optical baffle",front+1.31,front+1.49,3.31,"matte")
    box(parts,"Hood alignment dot",(CX-.06,CY+4.125,front+.36),
        (CX+.06,CY+4.145,front+.48),"white")
    controls(parts, rotations)
    rear_mount(parts,body.RING_FACE,3.43,1.61)
    return parts, rotations


def rear_mount(parts, seat, barrel_radius, optic_radius):
    """Shared Z flange and contact rail. The rear glass can vary within the same throat."""
    extrude(parts,"Rear mount core",seat-.30,seat-.19,barrel_radius,"black",bore=2.50)
    extrude(parts,"Rear silver flange",seat-.19,seat,3.19,"metal",bore=2.47)
    extrude(parts,"Rear silver bayonet",seat,seat+.27,2.60,"metal_dark",bore=2.42)
    extrude(parts,"Rear bayonet bright lip",seat+.27,seat+.32,2.60,"metal_face",bore=2.43)
    extrude(parts,"Rear light baffle",seat-.12,seat+.20,2.46,"matte",bore=optic_radius-.04,front=False)
    extrude(parts,"Recessed rear glass",seat-.22,seat+.10,optic_radius,"black",end_tile=REAR_GLASS,front=False)
    for x,y in body.mount_contact_positions():
        box(parts,"Rear contact carrier",(x-.135,y-.09,seat+.18),(x+.15,y+.14,seat+.29),"black")
        box(parts,"Gold electrical contact",(x-.043,y,seat+.29),(x+.078,y+.101,seat+.34),"gold")
    for theta in (22,112,202,292):
        a = math.radians(theta)
        x,y = CX+2.82*math.cos(a),CY+2.82*math.sin(a)
        box(parts,"Bayonet screw",(x-.055,y-.055,seat),(x+.055,y+.055,seat+.012),"metal_dark")


def translated(parts, offset):
    return [(name,tuple(round(a[i]+offset[i],6) for i in range(3)),
             tuple(round(b[i]+offset[i],6) for i in range(3)),faces) for name,a,b,faces in parts]


def display(mounted, extended):
    scale = .72 if mounted and extended else .77 if mounted else .94 if not extended else .78
    transforms = {key: value.copy() for key,value in body.DISPLAY.items()}
    transforms["gui"] = {"rotation":([24,150,0] if mounted else [20,233,0]),"scale":[scale]*3,
                         "translation":[0,0,0] if not mounted else [.80,-.25,0]}
    transforms["fixed"] = {"rotation":[5,215,0],"scale":[scale]*3}
    transforms["ground"] = {"translation":[0,2.5,0],"scale":[scale*.52]*3}
    return transforms


def move_rotations(poses, offset):
    return {i:{**pose, "origin":[pose["origin"][j]+offset[j] for j in range(3)]}
            for i,pose in poses.items()}


def make_files(key, parts, poses, extend, mounted=False):
    asset_model = {"gui_light":"front","textures":{"lens":"physical_camera:item/nikon_z24_120",
                  "glass":"physical_camera:item/front_lens_coating",
                  "particle":"physical_camera:item/nikon_z24_120"},
                  "display":display(mounted,extend),"elements":[]}
    if mounted:
        asset_model["textures"]["body"] = "physical_camera:item/nikon_z8"
        asset_model["textures"]["screen"] = "physical_camera:item/nikon_z8_lcd"
        for i,(name,a,b,faces) in enumerate(body.elements):
            asset_model["elements"].append({"from":a,"to":b,
                "faces":body.game_faces(name,faces,"#body"),
                **({"rotation":body.rotations[i]} if i in body.rotations else {})})
    for i,(name,a,b,faces) in enumerate(parts):
        assert bounds(a,b),(key,a,b)
        asset_model["elements"].append({"from":a,"to":b,"faces":game_faces(name,faces),
                                    **({"rotation":poses[i]} if i in poses else {})})
    fit_item_displays(asset_model, mounted)
    body.write_json(ASSETS/"models/item"/f"{key}.json",asset_model)
    body.write_json(ASSETS/"items"/f"{key}.json",
                    {"model":{"type":"minecraft:model","model":f"physical_camera:item/{key}"}})

def fit_item_displays(model, mounted):
    data = model["display"]
    data["fixed"] = body.fit_display(model["elements"],[0,0,0] if mounted else [0,-66,0],18.4,frame=True)
    if mounted:
        data["gui"] = body.fit_display(model["elements"],[24,150,0],14.5)


def write_zoom_components():
    short, poses = make_lens()
    moving = ("Front head", "Hood bayonet", "Hood lug", "Front legend", "Front protective", "Front filter",
              "Recessed filter", "Front glass", COATING, "Front optical baffle", "Hood alignment")
    fixed, fixed_poses, front = [], {}, []
    for index, part in enumerate(short):
        if part[0].startswith(moving):
            front.append(part)
        else:
            if index in poses:
                fixed_poses[len(fixed)] = poses[index]
            fixed.append(part)
    outer = []
    # Sleeve tails stay inside the next larger barrel throughout travel.
    extrude(outer,"Outer extension barrel",-5.02,-1.75,3.40,"tube")
    extrude(outer,"Outer extension lip",-5.12,-5.02,3.43,"tube_lip")
    extrude(front,"Inner extension barrel",FRONT+1.39,-3.12,3.15,"tube_inner")
    make_files("z8_zoom_body",fixed,fixed_poses,False,mounted=True)
    make_files("z8_zoom_outer",outer,{},False)
    make_files("z8_zoom_front",front,{},False)


def editable(key, parts, poses, extended=False, *, output=OUTPUT, texture="nikon_z24_120.png"):
    def identifier(value):
        return str(uuid.uuid5(uuid.NAMESPACE_URL,f"physical-camera/{key}/{value}"))
    groups = {}
    cubes = []
    for index,(name,a,b,faces) in enumerate(parts):
        uuid_value = identifier(index)
        texture_index = 1 if name == COATING else 0
        cube = {"name":name,"type":"cube","box_uv":False,"from":a,"to":b,
                "origin":[8,8,8],"uv_offset":[0,0],"uuid":uuid_value,
                "faces":body.face_json(faces,1,texture_index)}
        if index in poses:
            pose = poses[index]
            cube["origin"] = pose["origin"]
            cube["rotation"] = [0,0,pose["angle"]]
        cubes.append(cube)
        if name.startswith("Outer extension"):
            group = "Moving outer tube"
        elif name.startswith(("Inner extension","Extending sleeve","Front optical baffle","Front glass","Front coated glass",
                              "Front lip","Front head","Front protective","Front filter","Recessed filter","Hood")):
            group = "Moving inner tube and front head"
        elif name.startswith("Tripod foot"):
            group = "Tripod foot"
        elif "rear" in name.lower() or "bayonet" in name.lower() or "electrical" in name.lower():
            group = "Rear bayonet and contacts"
        else:
            group = "Fixed barrel and controls"
        groups.setdefault(group,[]).append(uuid_value)
    textures = []
    for i,(image,filename) in enumerate(((ATLAS,texture),(GLASS_ATLAS,"front_lens_coating.png"))):
        stream = io.BytesIO()
        image.save(stream,format="PNG")
        textures.append({"name":filename,"id":str(i),"path":filename,"width":image.width,"height":image.height,
                         "uv_width":image.width,"uv_height":image.height,"internal":True,"saved":True,
                         "uuid":identifier(filename),"source":"data:image/png;base64,"+
                         base64.b64encode(stream.getvalue()).decode()})
    model_elements = [{"from":a,"to":b,**({"rotation":poses[i]} if i in poses else {})}
                      for i,(_,a,b,faces) in enumerate(parts)]
    transforms = display(False,extended)
    transforms["fixed"] = body.fit_display(model_elements,[0,-66,0],18.4,frame=True)
    body.write_json(output/f"{key}.bbmodel",{"meta":{"format_version":"4.10","model_format":"java_block","box_uv":False},
        "name":key,"resolution":{"width":128,"height":128},"front_gui_light":True,
        "display":transforms,"elements":cubes,
        "outliner":[{"name":name,"origin":[8,8,8],"uuid":identifier(name),"children":indices}
                    for name,indices in groups.items()],
        "textures":textures})


def preview(short, short_poses, long, long_poses):
    background = (42,48,57)
    board = Image.new("RGB",(1380,1210),"#161c26")
    draw = ImageDraw.Draw(board)
    title = ImageFont.truetype("C:/Windows/Fonts/arialbd.ttf",42)
    label = ImageFont.truetype("C:/Windows/Fonts/arial.ttf",20)
    draw.text((38,24),"NIKKOR Z 24–120 mm f/4 S",font=title,fill="#f3f5f8")
    draw.text((40,84),"Minecraft Java  •  24 mm retracted and 120 mm extended",font=label,fill="#afbcca")
    center = (CX,CY,-.15)
    short,mesh_texture = preview_assets(short)
    long,_ = preview_assets(long)
    texture = [(0,mesh_texture)]
    body_tex = Image.open(ASSETS/"textures/item/nikon_z8.png").resize((256,256),Image.Resampling.NEAREST)
    attached = [(0,body_tex),(len(body.elements),mesh_texture)]
    views = [
        ("24 mm  /  side profile",(-1,0,0),short,31,center,short_poses,texture),
        ("120 mm  /  two-stage extension",(-1,0,0),long,31,(CX,CY,-2.6),long_poses,texture),
        ("L-Fn, S badge and focus switch",(-.94,.30,-1),short,27,center,short_poses,texture),
        ("Rear bayonet and contacts",(.34,.18,1),short,27,(CX,CY,1.65),short_poses,texture),
        ("On the Z 8  /  24 mm",(-.65,.24,-1),body.elements+short,20,(7.7,8.0,2.4),
         body.rotations|{len(body.elements)+i:pose for i,pose in short_poses.items()},attached),
        ("On the Z 8  /  120 mm",(-.65,.24,-1),body.elements+long,20,(7.7,8.0,.20),
         body.rotations|{len(body.elements)+i:pose for i,pose in long_poses.items()},attached),
    ]
    for i,(name,angle,parts,scale,centre,poses,textures) in enumerate(views):
        x,y = 38+i%2*660,126+i//2*355
        draw.rectangle((x,y,x+642,y+337),fill=background)
        board.paste(body.render(angle,643,296,scale,background,centre,
                               parts=parts,poses=poses,textures=textures),(x,y+42))
        draw.text((x+14,y+10),name,font=label,fill="#e2e8ef")
    board.save(OUTPUT/"nikon-z24-120-preview.png")
    body.render((-1,0,0),590,430,157,background,(CX-3.55,CY+.91,1.6),
                parts=short,poses=short_poses,textures=texture).save(OUTPUT/"s-line-detail.png")


def main():
    parser = argparse.ArgumentParser(description="Generate Minecraft models for the Z 24–120 mm zoom.")
    parser.add_argument("--pose", nargs=3, action="append", default=[], metavar=("FOCAL_MM","EXTENSION","OUTER_TRAVEL"),
                        help="also export a focal length with user-defined total and outer barrel travel")
    options = parser.parse_args()
    configs = [(24,0.0,0.0),(120,EXTENSION,3.15)]
    for focal,total,outer in options.pose:
        focal, total, outer = int(focal), float(total), float(outer)
        if not 24 < focal < 120 or any(focal == config[0] for config in configs):
            parser.error("each custom focal length must be unique and between 25 and 119 mm")
        if not 0 <= outer <= total <= EXTENSION:
            parser.error(f"require 0 <= outer travel <= total extension <= {EXTENSION}")
        configs.append((focal,total,outer))
    OUTPUT.mkdir(parents=True,exist_ok=True)
    ATLAS.save(ASSETS/"textures/item/nikon_z24_120.png")
    GLASS_ATLAS.save(ASSETS/"textures/item/front_lens_coating.png")
    short,short_poses = make_lens()
    long,long_poses = make_lens(EXTENSION,3.15)
    assert min(a[2] for _,a,_,_ in short) == FRONT
    assert math.isclose(min(a[2] for _,a,_,_ in long), FRONT-EXTENSION)
    fixed_names = {"Front focus ring","Wide zoom ring","Rear control ring","Rear silver bayonet"}
    assert [part for part in short if part[0] in fixed_names] == [part for part in long if part[0] in fixed_names]
    assert sum(name=="Gold electrical contact" for name, *_ in short) == 11
    for candidate in (.25,1.7,3.2):
        intermediate,_ = make_lens(candidate)
        assert math.isclose(min(a[2] for _,a,_,_ in intermediate),FRONT-candidate)
        assert [p for p in intermediate if p[0] in fixed_names] == [p for p in short if p[0] in fixed_names]
    for zoom,total,outer in configs:
        parts, poses = make_lens(total,outer)
        extended = total > 0
        shift = (8-CX,8-CY,8-(FRONT-total+REAR)/2)
        standalone = translated(parts,shift)
        standalone_poses = move_rotations(poses,shift)
        make_files(f"nikon_z24_120_{zoom}",standalone,standalone_poses,extended)
        make_files(f"nikon_z8_z24_120_{zoom}",parts,poses,extended,mounted=True)
        editable(f"nikon-z24-120-{zoom}mm",standalone,standalone_poses,extended)
    preview(short,short_poses,long,long_poses)
    write_zoom_components()
    print(f"Lens pieces: {len(short)} retracted, {len(long)} extended")


if __name__ == "__main__":
    main()
