"""Build Nikon's Z 58 mm f/0.95 Noct as a closed, stepped Minecraft item model."""
import argparse
import json
from math import ceil, cos, floor, hypot, pi, sin
from pathlib import Path

from PIL import Image, ImageChops, ImageDraw, ImageFilter

import make_assembly_diagram as diagram
import make_z24_120 as mesh
import make_z8 as body


LENGTH = 15.3
FRONT = body.RING_FACE-LENGTH
OUTPUT = body.EXPORT_ROOT/"nikon-z58-noct"
TEXTURE = "nikon_z58_noct.png"
ITEM = "nikkor_z_58_095_noct"
MOUNTED = "nikon_z8_z58_noct"
SCALE_RADIUS, STATUS_RADIUS = 4.985, 4.61
BADGE_PANEL = (-.75,.875,-3.50)
BADGE_Y, BADGE_Z = .19,13.85

# Object to image. Relative axial positions traced from Nikon's 17-element diagram.
GLASS = (
    (120,881,862,886,888,"aspherical"),(120,886,888,909,899,"standard"),
    (111,937,960,972,972,"standard"),(116,972,972,977,1003,"ed"),
    (124,1026,1005,1030,1044,"standard"),(115,1073,1046,1082,1084,"ed"),
    (107,1086,1084,1090,1108,"ed"),(104,1090,1108,1142,1119,"standard"),
    (88,1156,1168,1206,1175,"standard"),(88,1206,1175,1210,1217,"ed"),
    (90,1231,1217,1237,1251,"standard"),(83,1253,1251,1257,1275,"aspherical"),
    (83,1257,1275,1293,1284,"standard"),(70,1303,1291,1308,1306,"standard"),
    (70,1308,1306,1335,1320,"standard"),(70,1335,1320,1351,1354,"standard"),
    (70,1351,1354,1379,1364,"aspherical"),
)

# A slanted pixel wordmark, drawn as one continuous mark on the top of the barrel.
NOCT = (
    "#....# ..................",
    "##...# ...............#..",
    "#.#..# ..............#...",
    "#..#.# ..###...###..####.",
    "#...## .#...#.#......#...",
    "#....# .#...#.#.....#....",
    "#....# .#...#.#.....#..#.",
    "#....# ..###...###...##..",
)

def make_parts():
    parts, poses = [], {}
    x, y = mesh.CX, mesh.CY

    def ring(name,start,end,radius,material,**options):
        mesh.extrude(parts,name,FRONT+start,FRONT+end,radius,material,**options)

    def box(name,a,b,material,face=None):
        faces = ({side:mesh.PALETTE[material] if side == face else None for side in body.FACES}
                 if face else None)
        mesh.box(parts,name,(x+a[0],y+a[1],FRONT+a[2]),(x+b[0],y+b[1],FRONT+b[2]),material,faces)

    ring("Front hood bayonet",0,.39,4.875,"barrel",bore=4.50)
    ring("Recessed name ring",.39,.62,4.99,"edge",bore=3.88)
    ring("Filter thread and baffle",.62,.78,4.99,"matte",bore=3.75)
    ring("Front section of focus ring",.78,1.44,5.10,"matte",bore=3.81,ribs="focus",rear=False)
    mesh.front_element(parts,FRONT+1.34,3.86,GLASS[0])
    spans = (
        ("Wide manual focus ring",1.44,6.34,5.10,"matte","focus",None),
        ("Engraved distance scale",6.34,7.33,SCALE_RADIUS,"barrel",None,None),
        ("Front edge of OLED housing",7.33,7.63,STATUS_RADIUS,"barrel",None,None),
        ("OLED housing pocket",7.63,9.02,STATUS_RADIUS,"barrel",None,None,(1.125,4.25)),
        ("Rear edge of OLED housing",9.02,9.54,STATUS_RADIUS,"barrel",None,None),
        ("Tripod collar",9.54,10.52,4.46,"barrel",None,None),
        ("Outer shoulder",10.52,11.39,4.31,"barrel",None,None),
        ("Shoulder bevel",11.39,11.77,4.01,"collar",None,None),
        ("Control ring seat",11.77,11.98,3.71,"edge",None,None),
        ("Knurled control ring",11.98,12.88,3.66,"matte","control",None),
        ("Bayonet housing",12.88,15.0,3.55,"barrel",None,BADGE_PANEL),
    )
    mesh.solid_barrel(parts,[(name,FRONT+a,FRONT+b,*profile) for name,a,b,*profile in spans])

    def top_pixel(name, radius, left, front, size, tone):
        # Split squares at the shell's lattice boundaries so the print follows the barrel.
        grid = mesh.GRID
        edges = [left,*(i*grid for i in range(floor(left/grid)+1,ceil((left+size)/grid))),left+size]
        for a,b in zip(edges,edges[1:]):
            if b-a < 1e-6:
                continue
            centre = (a+b)/2
            row = (floor(centre/grid)+.5)*grid
            surface = mesh.shell_half(radius,row)
            box(name,(a,surface,front),(b,surface+.007,front+size),tone,"up")

    def top_text(name, label, radius, centre, z, width, colour=None):
        columns,pixels = body.mosaic_pixels(label)
        size = width/columns
        for col,row,tone in pixels:
            top_pixel(name,radius,centre+(col-columns/2)*size,z+row*size,size,colour or tone)

    # Cut the housing before inserting the glass. The black rim and the blue panel
    # share one recessed plane, with the barrel itself forming the wall around them.
    faces = dict.fromkeys(body.FACES)
    faces["up"] = (97,36,127,55)
    mesh.box(parts,"Recessed OLED panel and black mask",(x-1.125,y+4.25,FRONT+7.63),
             (x+1.125,y+4.272,FRONT+9.02),"black",faces)
    for col,row in ((0,0),(-1,1),(0,1),(1,1),(0,2)):
        top_pixel("Distance index",STATUS_RADIUS,col*.043-.021,7.45+row*.043,.043,"white")
    top_pixel("Housing alignment dot",STATUS_RADIUS,-.05,9.28,.10,"white")
    top_pixel("Collar alignment dot",4.46,-.05,9.63,.10,"white")

    # Print the gold script to the right of the screen, readable from behind the camera.
    for row,line in enumerate(NOCT):
        unit = .057
        for col,pixel in enumerate(line):
            if pixel == "#":
                top_pixel("Gold Noct lettering",STATUS_RADIUS,
                          1.48+(col+3-row//2)*unit,8.04+row*unit,unit,
                          "noct_gold_light" if row < 5 else "noct_gold")

    mesh.radial_control(parts,poses,"DISP bezel",FRONT+8.25,127,4.38,4.67,.36,"black")
    mesh.radial_control(parts,poses,"DISP button",FRONT+8.25,127,4.57,4.71,.274,"switch")
    top_text("DISP mosaic","DISP",STATUS_RADIUS,-1.82,8.19,.56)

    # White metres are nearer the viewfinder, gold feet nearer the focusing ring.
    for position,metric,imperial in ((-4.39,"0.6","2"),(-3.83,"","1.75"),(-2.78,"0.5",""),
                                      (-1.42,"m","ft"),(0,"∞",""),(1.41,"5","20"),
                                      (2.62,"3","10"),(3.66,"2","7"),(4.42,"1.5","5")):
        if metric == "∞":
            for row,line in enumerate((".##.##.","#..#..#",".##.##.")):
                for col,pixel in enumerate(line):
                    if pixel == "#":
                        top_pixel("Infinity engraving",SCALE_RADIUS,(col-3.5)*.047,6.96+row*.047,.047,"white")
        elif metric:
            top_text("Metric distance mosaic",metric,SCALE_RADIUS,position,6.97,.19+.063*len(metric))
        if imperial:
            top_text("Imperial distance mosaic",imperial,SCALE_RADIUS,position,6.57,
                     .18+.065*len(imperial),"gold")

    top_text("58/0.95 S mosaic","58/0.95 S",3.55,0,13.99,1.65)
    top_pixel("Bayonet index",3.55,-.077,14.52,.154,"white")
    mesh.s_line_plate(parts,x+BADGE_PANEL[2],y+BADGE_Y,FRONT+BADGE_Z)

    mesh.radial_control(parts,poses,"L-Fn bezel",FRONT+8.28,165,4.42,4.78,.51,"edge")
    mesh.radial_control(parts,poses,"L-Fn button",FRONT+8.28,165,4.69,4.86,.35,"switch")
    mesh.side_inscription(parts,"L-Fn mosaic",STATUS_RADIUS,FRONT+7.98,1.96,.60,"L-Fn")

    # Lower-left radial axis follows the curvature of the tripod collar.
    # Embed the knob's inner face in the collar so it is supported across its full width.
    mesh.radial_control(parts,poses,"Tripod collar lock knob",FRONT+10.18,211.5,4.14,5.02,.93,"switch",knurled=True)
    box("Tripod foot socket",(-1.28,-4.60,9.13),(1.28,-4.12,10.86),"edge")
    for i in range(7):
        lo = -5.77+i*.18
        box("Tripod foot strut",(-1.15,lo,8.78+i*.084),(1.15,lo+.18,10.22+i*.111),"barrel")
    box("Tripod foot pad",(-1.38,-6.06,6.90),(1.38,-5.77,10.38),"collar")
    box("Tripod foot sole",(-1.25,-6.14,7.03),(1.25,-6.06,10.27),"matte","down")

    mesh.rear_mount(parts,body.RING_FACE,3.55,2.39)

    # Pixel-first engraving on the annular front seat; only north faces carry the colour.
    step = .060
    def front_text(label, center, pixel_size, gold_range=range(0)):
        span,pixels = body.mosaic_pixels(label)
        for col,row,tone in pixels:
            angle = center+(col+.5-span/2)*pixel_size/4.14
            radius = 4.25-(row-1)*pixel_size
            a,b = round(radius*cos(angle)/step)*step,round(radius*sin(angle)/step)*step
            tone = "noct_gold" if col in gold_range else tone
            key = (round(a/step),round(b/step))
            engravings[key] = tone
    engravings = {}
    front_text("NIKKOR",pi/2,.071)
    prefix = body.mosaic_pixels("Z 58mm 1:0.95 S ")[0]+1
    gold = body.mosaic_pixels("Noct")[0]
    front_text("Z 58mm 1:0.95 S Noct Ø82",3*pi/2,.069,range(prefix,prefix+gold))
    for (i,j),material in engravings.items():
        a,b = i*step,j*step
        box("Front-ring inscription mosaic",(a-step/2,b-step/2,.384),(a+step/2,b+step/2,.39),
            material,"north")
    return parts,poses


def assembly(mounted, standalone):
    parts = diagram.project(mounted)
    lens = diagram.project(standalone)
    scale = diagram.fit_scale(parts)
    place = diagram.center_on_canvas(parts,scale,diagram.GLASS_GRID)
    glass = Image.new("RGBA",(diagram.GLASS_GRID,diagram.GLASS_GRID))
    draw = ImageDraw.Draw(glass)
    for radius,a,b,c,d,material in GLASS:
        def curve(edge,centre,step):
            t = step/64
            z = edge+(centre-edge)*(1-t*t)**.64
            return place(-mesh.CX+3.86*t*radius/120,-FRONT-1.34-(z-886)*.026)
        points = [curve(a,b,i) for i in range(-64,65)]+[curve(c,d,i) for i in range(64,-65,-1)]
        diagram.draw_glass(draw,points,diagram.GLASS[material])
    interior = diagram.mask(lens,place,diagram.GLASS_GRID).filter(ImageFilter.MinFilter(7))
    glass.putalpha(ImageChops.multiply(glass.getchannel("A"),interior))
    silhouette = diagram.mask(parts,diagram.center_on_canvas(parts,scale,diagram.OUTLINE_GRID),diagram.OUTLINE_GRID)
    Image.alpha_composite(glass,diagram.outline(diagram.stroke(silhouette))).save(
        body.ASSETS/"textures/gui/z8_with_58_noct_plan.png")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--editable-dir",type=Path,help="export the editable lens and a model preview")
    parser.add_argument("--assets-dir",type=Path,default=OUTPUT/"review/assets/physical_camera",
                        help="stage item resources for model review")
    options = parser.parse_args()
    output = options.editable_dir
    body.ASSETS = mesh.ASSETS = options.assets_dir
    for directory in ("models/item","items","textures/item","textures/gui"):
        (body.ASSETS/directory).mkdir(parents=True,exist_ok=True)
    mesh.swatch("noct_gold","#d4a622")
    mesh.swatch("noct_gold_light","#f4d266")
    front_tile = mesh.FRONT_GLASS

    def noct_glass(u,v,_x,_y):
        x,y = 2*u-1,2*v-1
        radius = hypot(x,y)
        curve = max(0,1-abs(radius-.86)/.17)
        blue = max(0,1-abs(y+.51+.20*x*x)/.32)*max(0,1-abs(x+.13)/1.02)
        amber = max(0,1-hypot((x+.13)*1.3,(y-.28)*1.8))
        tint = (16+19*curve+50*blue+40*amber,24+22*curve+71*blue+38*amber,
                34+26*curve+92*blue+8*amber)
        return tuple(3*round(c/3) for c in tint)

    mesh.tile(front_tile,noct_glass)
    mesh.tile((97,36,127,55),lambda u,v,x,y: (13+int(8*v),19+int(9*v),33+int(12*v))
              if 1 < x < 28 and 1 < y < 17 else (7,9,13))
    mesh.ATLAS.save(body.ASSETS/"textures/item"/TEXTURE)
    parts,poses = make_parts()
    offset = (8-mesh.CX,8.5-mesh.CY,8-FRONT-LENGTH/2)
    centered = mesh.translated(parts,offset)
    centered_poses = mesh.move_rotations(poses,offset)
    mesh.make_files(ITEM,centered,centered_poses,False)
    mesh.make_files(MOUNTED,parts,poses,False,mounted=True)
    for name in (ITEM,MOUNTED):
        path = body.ASSETS/"models/item"/f"{name}.json"
        data = json.loads(path.read_text(encoding="utf-8"))
        for key in ("lens","particle"):
            data["textures"][key] = f"physical_camera:item/{Path(TEXTURE).stem}"
        if name == ITEM:
            data["display"]["gui"]["scale"] = [.87]*3
        body.write_json(path,data)
    mounted = diagram.load_model(MOUNTED)
    assembly(mounted,mounted[len(body.elements):])
    if output:
        output.mkdir(parents=True,exist_ok=True)
        mesh.editable("nikon-z58-noct",centered,centered_poses,output=output,texture=TEXTURE)
        parts, atlas = mesh.preview_assets(centered)
        body.render((-1,0,0),760,510,210,(90,96,105),
                    centre=(8,8.5+BADGE_Y,8+BADGE_Z-LENGTH/2),
                    parts=parts,poses=centered_poses,textures=[(0,atlas)]).save(output/"noct-s-badge-review.png")


if __name__ == "__main__":
    main()
