"""Build the NIKKOR Z 14–24 mm f/2.8 S on the Z 8's 0.1-unit/mm lattice."""
import argparse
import json
from itertools import groupby
from math import atan2, cos, degrees, exp, hypot, radians, remainder, sin, sqrt, tau
from pathlib import Path
from shutil import copyfile

import numpy as np
from PIL import Image, ImageChops, ImageDraw, ImageFilter

import make_assembly_diagram as diagram
import make_assembly_previews as preview
import make_z24_120 as mesh
import make_z8 as body
import voxel_profile

ITEM = "nikkor_z_14_24"
MOUNTED = "nikon_z8_z14_24"
TEXTURE = "nikon_z14_24.png"
LENGTH = 12.45
FRONT = body.RING_FACE-LENGTH

# Relative optical surface positions traced from the Nikon section illustration.
# Radius, front edge/centre, rear edge/centre, glass type.
GLASS = (
    (142,177,137,211,151,"aspherical"), (91,244,217,266,232,"aspherical"),
    (76,275,251,282,275,"ed"), (75,282,275,289,303,"standard"),
    (50,396,373,400,391,"standard"), (50,400,391,414,398,"standard"),
    (51,470,445,477,458,"standard"), (51,477,458,492,477,"standard"),
    (53,495,489,506,505,"standard"), (52,513,507,527,515,"standard"),
    (54,543,527,551,546,"ed"), (56,559,547,568,555,"standard"),
    (56,570,562,576,575,"ed"), (56,590,576,596,599,"ed"),
    (55,602,601,610,609,"standard"), (57,622,615,627,629,"aspherical"),
)


# Axial distances run from the foremost petal to the Z flange. West is the
# operator's left. The buttons share an axial station and wrap down that side.
RING_GRID = .125
RIM_GRID = .125
FOCUS_RADIUS = 4.425
ZOOM_RADIUS = 4.105
HOUSING_RADIUS = 3.74
REAR_RADIUS = 3.49
PANEL = (-.75,.88,-3.45)
OLED_TILE = (98,36,126,60)

# The same corner projects at sin(angle) on the side and cos(angle) overhead.
# A shallow external scallop meets a deeper bevel on the inside of the rim.
PETAL_PROFILE = ((0,0),(17,0),(22,.035),(28,.19),(34,.40),(37,.43),
                 (40,.30),(44,.10),(48,.035),(58,0),(90,0))
HOOD_RADIUS, HOOD_BORE = 4.405,4.045
FRONT_GLASS_RADIUS = 3.26
FRONT_GLASS_VERTEX = .32
FRONT_GLASS_SAG = 1.17
ADJACENT = (("west",-1,0),("east",1,0),("down",0,-1),("up",0,1))


def engraving(parts, name, label, z, angle, radius, height):
    """Put each shade of the shared Z-lens mosaic on the stepped shell."""
    width,pixels = mesh.lens_pixels(label)
    pixel = height/5
    for col,row,tone in pixels:
        offset = (col+.5-width/2)*pixel
        axial = z+(row-2.5)*pixel
        theta = radians(angle)-offset/radius
        if theta < radians(135):
            x = radius*cos(theta)
            surface = mesh.shell_half(radius,x)
            put(parts,name,(x-pixel/2,surface,axial),
                (x+pixel/2,surface+.008,axial+pixel),tone,"up")
        else:
            y = radius*sin(theta)
            surface = -mesh.shell_half(radius,y)
            put(parts,name,(surface-.008,y-pixel/2,axial),
                (surface,y+pixel/2,axial+pixel),tone,"west")

def put(parts,name,a,b,material,face=None,uv=None):
    faces = {key: (uv or mesh.PALETTE[material]) if key == face else None for key in body.FACES} if face else None
    mesh.box(parts,name,(mesh.CX+a[0],mesh.CY+a[1],FRONT+a[2]),(mesh.CX+b[0],mesh.CY+b[1],FRONT+b[2]),material,faces)


def petal_setback(i,j):
    angle = degrees(atan2(abs(j+.5),abs(i+.5)))
    for (left,start),(right,end) in zip(PETAL_PROFILE,PETAL_PROFILE[1:]):
        if angle <= right:
            t = (angle-left)/(right-left)
            outline = start+(end-start)*t*t*(3-2*t)
            radius = hypot(i+.5,j+.5)*RIM_GRID
            inward = max(0,min(1,(HOOD_RADIUS-radius)/(HOOD_RADIUS-HOOD_BORE)))
            return outline*(1+.64*inward*inward)
    return PETAL_PROFILE[-1][1]


def sculpt_front(parts):
    """Join the four petals, preserving the mirrored scallops in side and top views."""
    step = RIM_GRID
    cells = {(i,j): round(petal_setback(i,j)/.0625)*.0625
             for j,spans in voxel_profile.rows(HOOD_RADIUS,HOOD_BORE,step).items()
             for a,b in spans for i in range(a,b)}
    back = 1.235
    for (i,j),front in cells.items():
        x,y = i*step,j*step
        x1,y1 = x+step,y+step
        put(parts,"Hood scallop edge",(x,y,front),(x1,y1,front+.009),"edge","north")
        for side,dx,dy in ADJACENT:
            key = i+dx,j+dy
            other = cells.get(key,back)
            if other <= front:
                continue
            inside = key not in cells and hypot(key[0]+.5,key[1]+.5) < hypot(i+.5,j+.5)
            if inside:
                # The shallow turned ridges follow the inner wall back to the lens seat.
                edges = [front]+[z for z in (.43,.49,.58,.64,.74,.80,.91,.97) if front < z < other]+[other]
                for a,b in zip(edges,edges[1:]):
                    material = "tube_lip" if a in (.43,.58,.74,.91) else "matte"
                    put(parts,"Hood inner baffle",(x,y,a),(x1,y1,b),material,side)
            else:
                put(parts,"Hood petal skirt",(x,y,front),(x1,y1,other),"barrel",side)
    for a,b,bore in ((.95,1.03,3.97),(1.03,1.12,3.91),(1.12,1.235,3.81)):
        ring(parts,"Front glass retaining ledge",a,b,4.30,"matte",bore=bore,rear=False)
    ring(parts,"Recessed front element seat",1.24,1.62,4.31,"black",bore=3.24,rear=False)
    # Viewed from above, the shallow guide runs across the broad top petal.
    for i in range(-25,25):
        left = i*step
        y = mesh.shell_half(HOOD_RADIUS,left+step/2,step)
        put(parts,"Top hood guide",(left,y,.93),(left+step,y+.009,1.085),"black","up")
        put(parts,"Top hood guide shoulder",(left,y,1.085),(left+step,y+.012,1.13),"tube_lip","up")
    # The central side petal has a turned shoulder that sweeps forward into
    # each notch. Apply it to both sides at their actual stepped surface.
    for j in range(-22,22):
        y = j*step
        mid = abs(y+step/2)
        t = min(1,max(0,(mid-1.73)/1.02))
        shoulder = .99-.65*t*t*(3-2*t)
        outer = voxel_profile.half_width(HOOD_RADIUS,j,step)
        front = cells[outer-1,j]
        z = max(shoulder,front+.016)
        x = outer*step
        for side,left,right in (("east",x,x+.008),("west",-x-.008,-x)):
            put(parts,"Side petal shoulder",(left,y,z),(right,y+step,z+.045),"tube_lip",side)
            put(parts,"Side petal seam",(left,y,z+.045),(right,y+step,z+.072),"edge",side)
    for x in (-3.16,3.16):
        put(parts,"Hood bayonet tab",(x-.17,2.75,1.07),(x+.17,2.97,1.235),"edge")


def front_glass(parts):
    """Sample a convex cap, then join adjacent depth levels with glass faces."""
    step = RIM_GRID
    radius = FRONT_GLASS_RADIUS
    curvature = (radius*radius+FRONT_GLASS_SAG*FRONT_GLASS_SAG)/(2*FRONT_GLASS_SAG)
    depth_step = .0625
    surface = {}

    def mapped_glass(x,y,x1,y1):
        return body.crop(mesh.FRONT_GLASS,max(0,.5-x1/(2*radius)),max(0,.5-y1/(2*radius)),
                         min(1,.5-x/(2*radius)),min(1,.5-y/(2*radius)))

    for j,spans in voxel_profile.rows(radius,0,step).items():
        for a,b in spans:
            for i in range(a,b):
                r2 = ((i+.5)**2+(j+.5)**2)*step*step
                sag = r2/(curvature+sqrt(curvature*curvature-r2))
                surface[i,j] = FRONT_GLASS_VERTEX+round(sag/depth_step)*depth_step
            # Consecutive cells at the same depth share a face and continuous UVs.
            y,y1 = j*step,(j+1)*step
            for front,cells in groupby(range(a,b),key=lambda i: surface[i,j]):
                run = list(cells)
                x,x1 = run[0]*step,(run[-1]+1)*step
                put(parts,"Convex front glass",(x,y,front),(x1,y1,front+.008),
                    "black","north",mapped_glass(x,y,x1,y1))
    for (i,j),front in surface.items():
        x,y = i*step,j*step
        x1,y1 = x+step,y+step
        for side,dx,dy in ADJACENT:
            other = surface.get((i+dx,j+dy),FRONT_GLASS_VERTEX+FRONT_GLASS_SAG+.05)
            if other > front:
                put(parts,"Convex glass step",(x,y,front),(x1,y1,other),
                    "black",side,mapped_glass(x,y,x1,y1))

def ring(parts,name,a,b,radius,material,**kwargs):
    mesh.extrude(parts,name,FRONT+a,FRONT+b,radius,material,**kwargs)


# Each tile stores several periods so a single UV span can cross multiple ribs.
RIB_TEXTURE = {
    "Focus ring": (80,41,(0,26,96,30),(2,44,6,74)),
    "Zoom ring": (70,40,(0,31,96,35),(8,44,12,74)),
    "Rear control ring": (82,38,(0,36,96,40),(14,44,18,74)),
}


def ribbed_wall(parts, start):
    """Map longitudinal ribs around the lattice without adding a mesh per rib."""
    for i in range(start,len(parts)):
        name,a,b,faces = parts[i]
        if name not in RIB_TEXTURE:
            continue
        count,_,horizontal,vertical = RIB_TEXTURE[name]
        for face in faces.keys() - {"north","south"}:
            x,x1 = a[0]-mesh.CX,b[0]-mesh.CX
            y,y1 = a[1]-mesh.CY,b[1]-mesh.CY
            if face == "up":
                angles = atan2(y1,x),atan2(y1,x1)
            elif face == "down":
                angles = atan2(y,x),atan2(y,x1)
            elif face == "west":
                angles = atan2(y1,x),atan2(y,x)
            else:
                angles = atan2(y1,x1),atan2(y,x1)
            period = angles[0]*count/tau % 1
            travel = abs(remainder(angles[1]-angles[0],tau))*count/tau
            first,last = 2+period*8,2+(period+travel)*8
            if face in ("up","down"):
                u,v,U,V = horizontal
                faces[face] = (u+first,v,min(u+last,U-2),V)
            else:
                u,v,U,V = vertical
                faces[face] = (u,v+first,U,min(v+last,V-2))


def prepare_texture():
    # Keep texture islands separate from the OLED and the shared front/rear glass.
    for _,level,along,across in RIB_TEXTURE.values():
        def groove(pixel):
            shade = (pixel-2)%8
            value = level+(-19,-15,-8,2,11,9,4,-5)[shade]
            return value,value+2,value+5
        mesh.tile(along,lambda u,v,x,y: groove(x))
        mesh.tile(across,lambda u,v,x,y: groove(y))
    def oled(u,v,x,y):
        if 3 <= x <= 24 and 3 <= y <= 20:
            if min(x-3,24-x,y-3,20-y) == 0:
                return 11,12,18
            return 13+int(7*(1-u)),15+int(10*(1-u)),25+int(14*(1-u))
        return 12,12,14
    mesh.tile(OLED_TILE,oled)

    def coating(u,v,x,y):
        x,y = 2*u-1,2*v-1
        r = hypot(x,y)
        arc = exp(-((r-.76)/.12)**2-((x+.34)/.44)**2) if y < 0 else 0
        broad = exp(-((x+.70)/.34)**2-((y+.10)/.72)**2)
        ring = exp(-((r-.38)/.08)**2)
        return (round(18+67*broad+35*arc+17*ring),round(16+55*broad+24*arc+13*ring),
                round(19+55*broad+30*arc+11*ring))
    mesh.tile(mesh.FRONT_GLASS,coating)


def lens_parts():
    parts, poses = [], {}
    sculpt_front(parts)
    front_glass(parts)
    ring(parts,"Front name band",1.235,2.24,4.425,"barrel",bore=3.74,rear=False)
    spans = (
        ("Focus ring",2.24,3.77,FOCUS_RADIUS,"matte",None),
        ("Focus ring rear shoulder",3.77,3.87,4.39,"tube",None),
        ("Taper upper",3.87,4.09,4.30,"tube",None),
        ("Taper middle",4.09,4.31,4.22,"tube",None),
        ("Taper lower",4.31,4.73,4.14,"tube",None),
        ("Zoom ring",4.73,6.77,ZOOM_RADIUS,"matte",None),
        ("Focal scale",6.77,7.27,4.015,"barrel",None),
        ("Display housing front",7.27,7.68,HOUSING_RADIUS,"barrel",None),
        ("OLED pocket",7.68,8.89,HOUSING_RADIUS,"barrel",None,(1.125,3.50)),
        ("Display housing rear",8.89,9.52,HOUSING_RADIUS,"barrel",None),
        ("Rear shoulder",9.52,9.57,3.62,"tube",None),
        ("Rear control ring",9.57,10.57,3.58,"edge",None),
        ("Mount collar",10.57,12.30,REAR_RADIUS,"barrel",PANEL),
    )
    start = len(parts)
    mesh.solid_barrel(parts,[(name,FRONT+a,FRONT+b,radius,material,None,*cuts)
                             for name,a,b,radius,material,*cuts in spans],step=RING_GRID)
    ribbed_wall(parts,start)

    put(parts,"OLED black frame",(-1.125,3.501,7.71),(1.125,3.545,8.87),"edge")
    put(parts,"OLED dark glass",(-1.03,3.545,7.76),(1.03,3.558,8.82),"black","up",OLED_TILE)

    # Both controls are centred beside the screen, DISP above the larger L-Fn.
    for name,angle,radius,inset,outer in (("DISP",128,.35,3.62,3.85),("L-Fn",160,.46,3.62,3.91)):
        z = FRONT+8.28
        mesh.radial_control(parts,poses,name+" recess",z,angle,inset-.08,outer-.04,radius+.10,"black")
        mesh.radial_control(parts,poses,name+" button",z,angle,inset+.05,outer,radius,"switch")

    for mark,angle in zip(("14","15","16","18","20","24"),(90,98,109,123,142,163)):
        engraving(parts,"Focal length "+mark,mark,7.00,angle,4.015,.235)
    put(parts,"White zoom index",(-.055,3.755,7.38),(.055,3.777,7.51),"white","up")
    engraving(parts,"Front name","NIKKOR Z 14-24mm 1:2.8 S",1.80,90,4.405,.22)
    engraving(parts,"Top designation","14-24/2.8 S",10.97,90,REAR_RADIUS,.26)
    mount_top = mesh.shell_half(REAR_RADIUS,0)
    put(parts,"White mounting index",(-.065,mount_top,11.78),(.065,mount_top+.021,11.915),"white","up")

    # The focus switch and S badge share the recessed left face.
    panel_x = round(PANEL[2]/RING_GRID)*RING_GRID
    put(parts,"A/M switch bezel",(panel_x-.025,.22,10.55),(panel_x,.64,11.77),"edge")
    put(parts,"A/M switch track",(panel_x-.034,.27,10.63),(panel_x-.025,.59,11.69),"black","west")
    put(parts,"A/M selector",(panel_x-.14,.305,10.69),(panel_x-.034,.56,11.16),"switch")
    put(parts,"A/M selector white index",(panel_x-.145,.33,11.06),(panel_x-.14,.54,11.11),"white","west")

    def left_print(label,y,z,height,flat_surface=None):
        columns,pixels = mesh.lens_pixels(label)
        pixel = height/5
        for column,row,tone in pixels:
            axial = z+(column-columns/2)*pixel
            bottom = y+(1.5-row)*pixel
            surface = (-mesh.shell_half(HOUSING_RADIUS,bottom+pixel/2)
                       if flat_surface is None else flat_surface)
            put(parts,label+" engraving",(surface-.008,bottom,axial),
                (surface,bottom+pixel,axial+pixel),tone,"west")

    left_print("DISP",3.15,8.28,.155)
    left_print("L-Fn",1.99,8.28,.175)
    left_print("A",.72,10.65,.135,panel_x)
    left_print("M",.72,11.66,.135,panel_x)
    mesh.s_line_plate(parts,mesh.CX+panel_x,mesh.CY-.35,FRONT+11.155,readable=True)
    mesh.rear_mount(parts,body.RING_FACE,REAR_RADIUS,1.40)
    return parts, poses

def make_plan():
    mounted = diagram.load_model(MOUNTED)
    silhouette = diagram.project(mounted)
    lens = diagram.project(mounted[len(body.elements):])
    scale = diagram.fit_scale(silhouette)
    place = diagram.center_on_canvas(silhouette,scale,diagram.GLASS_GRID)
    glass = Image.new("RGBA",(diagram.GLASS_GRID,diagram.GLASS_GRID))
    draw = ImageDraw.Draw(glass)
    for radius,a,b,c,d,material in GLASS:
        def curve(edge,centre,i):
            t = i/48
            z = edge+(centre-edge)*(1-t*t)**.66
            return place(-mesh.CX+3.72*t*radius/142,-FRONT-1.23-(z-137)*.0202)
        points = [curve(a,b,i) for i in range(-48,49)]
        points += [curve(c,d,i) for i in range(48,-49,-1)]
        diagram.draw_glass(draw,points,diagram.GLASS[material])
    lens_mask = diagram.mask(lens,place,diagram.GLASS_GRID).filter(ImageFilter.MinFilter(7))
    glass.putalpha(ImageChops.multiply(glass.getchannel("A"),lens_mask))
    outline = diagram.mask(silhouette,diagram.center_on_canvas(silhouette,scale,diagram.OUTLINE_GRID),diagram.OUTLINE_GRID)
    Image.alpha_composite(glass,diagram.outline(diagram.stroke(outline))).save(
        body.ASSETS/"textures/gui/z8_with_14_24_plan.png")


def render_item(name, path, view=preview.VIEW, size=(640,352), *, clockwise=0, background=None):
    parts,poses,atlas,centre,extent = preview.load(name,1,view=view)
    width,height = size
    if clockwise == 90:
        width,height = height,width
    fit = min((width-30)/extent[0],(height-30)/extent[1])
    image = body.render(view,width,height,fit,background or preview.BACKGROUND,centre,
                        parts=parts,poses=poses,textures=[(0,atlas)])
    if background is None:
        pixels = np.asarray(image)
        image.putalpha(Image.fromarray(np.where(np.all(pixels==preview.BACKGROUND,axis=2),0,255).astype(np.uint8)))
    if clockwise == 90:
        image = image.transpose(Image.Transpose.ROTATE_270)
    image.save(path)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--editable-dir",type=Path)
    parser.add_argument("--views-dir",type=Path)
    parser.add_argument("--assets-dir",type=Path,
                        default=body.EXPORT_ROOT/"z14-24-review"/"assets"/"physical_camera",
                        help="stage the revised item assets outside the source resource tree")
    options = parser.parse_args()
    export = options.editable_dir
    original = body.ASSETS
    body.ASSETS = mesh.ASSETS = options.assets_dir
    for directory in ("models/item","items","textures/item","textures/gui"):
        (body.ASSETS/directory).mkdir(parents=True,exist_ok=True)
    for filename in ("nikon_z8.png","nikon_z8_lcd.png"):
        name = Path("textures/item")/filename
        if (original/name).resolve() != (body.ASSETS/name).resolve():
            copyfile(original/name,body.ASSETS/name)
    prepare_texture()
    mesh.ATLAS.save(body.ASSETS/"textures/item"/TEXTURE)
    parts,poses = lens_parts()
    offset = (8-mesh.CX,8-mesh.CY,8-FRONT-LENGTH/2)
    centred,centred_poses = mesh.translated(parts,offset),mesh.move_rotations(poses,offset)
    mesh.make_files(ITEM,centred,centred_poses,False)
    mesh.make_files(MOUNTED,parts,poses,False,mounted=True)
    for name in (ITEM,MOUNTED):
        path = body.ASSETS/"models/item"/f"{name}.json"
        model = json.loads(path.read_text(encoding="utf-8"))
        model["textures"]["lens"] = model["textures"]["particle"] = "physical_camera:item/nikon_z14_24"
        del model["textures"]["glass"]
        body.write_json(path,model)
    make_plan()
    render_item(MOUNTED,body.ASSETS/"textures/gui/assembly_preview_14_24.png")
    if export:
        export.mkdir(parents=True,exist_ok=True)
        mesh.editable("nikon-z14-24",centred,centred_poses,output=export,texture=TEXTURE)
    if options.views_dir:
        options.views_dir.mkdir(parents=True,exist_ok=True)
        for name,view,roll in (("top",(0,1,-.001),90),("upper-front",(0,.84,-.54),90),
                               ("operator-left-front",(-.88,.26,-.47),0),("operator-left",(-1,0,0),0),
                               ("front",(0,.015,-1),0),("mounted",(-.72,.4,-.75),0)):
            render_item(MOUNTED if name == "mounted" else ITEM,options.views_dir/f"{name}.png",
                        view,(890,540),clockwise=roll,background=(100,107,119))


if __name__ == "__main__":
    main()
