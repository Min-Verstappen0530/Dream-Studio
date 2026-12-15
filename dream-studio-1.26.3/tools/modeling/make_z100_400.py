"""Generate stepped exterior models and the Z 8 assembly diagram for the Z 100–400."""

import argparse
from copy import deepcopy
from math import cos, sin
from pathlib import Path
from PIL import Image, ImageChops, ImageDraw, ImageFilter
import make_assembly_diagram as diagram
import make_z24_120 as mesh
import make_z8 as body

ASSETS = body.ASSETS
MOUNT = body.RING_FACE
LENGTH, TRAVEL = 22.2, 4.9  # Model units at 10 mm per unit.
OFFSET = 9
FRONT = MOUNT - LENGTH + OFFSET
SCALE = .72  # Keep block-model coordinates in range, then compensate in hand transforms.

BADGE_PANEL = (.875,2.125,-4.25)


def make_parts():
    fixed, front, poses = [], [], {}

    def cylinder(target, name, start, end, radius, material, **options):
        mesh.extrude(target,name,FRONT+start,FRONT+end,radius,material,**options)

    cylinder(front,"Hood bayonet rim",0,.53,4.24,"edge",bore=3.86)
    cylinder(front,"Front lip",.53,1.05,4.35,"matte",bore=3.75)
    cylinder(front,"Recessed filter seat",.47,.95,4.05,"edge",bore=3.62)
    mesh.front_element(front,FRONT+.74,3.47,GLASS[0])
    cylinder(front,"Front optical baffle",.68,1.15,3.99,"matte",bore=3.46)
    cylinder(front,"Extending sleeve",1.13,7.80,3.93,"tube")
    spans = (
        ("Nose shoulder",1.05,1.45,4.45,"barrel",None,None),
        ("Nose bevel",1.45,1.72,4.56,"collar",None,None),
        ("Front designation band",1.72,2.55,4.79,"barrel",None,None),
        ("Wide zoom ring",2.55,7.10,4.90,"matte","zoom",None),
        ("Focal scale bevel",7.10,7.72,4.85,"barrel",None,None),
        ("L-Fn2 button band",7.72,9.76,4.72,"barrel",None,BADGE_PANEL),
        ("Focus ring",9.76,11.65,4.74,"matte","focus",None),
        ("Front edge of OLED housing",11.65,12.66,4.57,"barrel",None,None),
        ("OLED housing pocket",12.66,13.84,4.41,"barrel",None,None,(1.125,4.125)),
        ("Rear edge of OLED housing",13.84,14.27,4.41,"barrel",None,None),
        ("Knurled control ring",14.27,15.00,4.41,"edge","control",None),
        ("Collar front index",15.00,15.68,4.38,"barrel",None,None),
        ("Tripod collar",15.68,18.71,4.18,"barrel",None,None),
        ("Rear shoulder",18.71,19.76,3.89,"collar",None,None),
        ("Switch housing",19.76,22.05,3.52,"barrel",None,None),
    )
    mesh.solid_barrel(fixed,[(name,FRONT+a,FRONT+b,*profile) for name,a,b,*profile in spans])
    mesh.rear_mount(fixed,MOUNT+OFFSET,3.48,2.16)
    x, y = mesh.CX, mesh.CY

    def box(name, a, b, material):
        mesh.box(fixed,name,(x+a[0],y+a[1],FRONT+a[2]),(x+b[0],y+b[1],FRONT+b[2]),material)

    def button(name,z,angle,seat,radius):
        mesh.radial_control(fixed,poses,name+" bezel",FRONT+z,angle,seat-.15,seat+.14,radius,"edge")
        mesh.radial_control(fixed,poses,name+" button",FRONT+z,angle,seat+.03,seat+.21,radius*.71,"switch")

    for angle in (0,90,180,270):
        button("L-Fn2",8.70,angle,4.72,.52)
    button("L-Fn",13.29,180,4.41,.52)
    faces = dict.fromkeys(body.FACES)
    faces["up"] = (97,36,127,55)
    mesh.box(fixed,"Recessed OLED panel and black mask",(x-1.125,y+4.125,FRONT+12.66),
             (x+1.125,y+4.238,FRONT+13.84),"black",faces)
    button("DISP",13.27,128,4.32,.40)
    for h, name in ((.26,"AF/MF"),(-.72,"Focus limiter")):
        box(name+" recess",(-3.59,h-.25,20.41),(-3.38,h+.25,21.47),"black")
        box(name+" switch",(-3.66,h-.17,20.83),(-3.57,h+.17,21.14),"switch")
    mesh.s_badge(fixed,BADGE_PANEL,1.86,FRONT+7.67,.045)
    mesh.inscription(fixed,"Side NIKKOR mosaic","west",x+BADGE_PANEL[2],
                     FRONT+7.87,y+2.12,.82,"NIKKOR")
    mesh.curved_top_text(fixed,"Front designation",FRONT+2.05,4.79,4.46,.18,"NIKKOR Z 100-400mm 1:4.5-5.6 VR S")
    mesh.curved_top_text(fixed,"Lens name",FRONT+20.38,3.52,.96,.15,"NIKKOR")
    mesh.curved_top_text(fixed,"Lens specification",FRONT+21.22,3.52,2.64,.15,"100-400/4.5-5.6 S")
    mesh.side_inscription(fixed,"DISP lettering",4.41,FRONT+13.40,3.15,.43,"DISP")
    mesh.side_inscription(fixed,"L-Fn2 mosaic",4.72,FRONT+8.33,.85,.65,"L-Fn2")
    mesh.side_inscription(fixed,"L-Fn mosaic",4.41,FRONT+12.92,.90,.57,"L-Fn")
    for label,z in (("A",20.40),("M",21.44)):
        mesh.side_inscription(fixed,"Focus mode mosaic",3.54,FRONT+z,.79,.19,label)
    for label,z in (("FULL",20.22),("∞–3m",21.08)):
        mesh.side_inscription(fixed,"Focus limiter mosaic",3.54,FRONT+z,-.30,.49,label)
    for u,label in zip((x-.60,x-.29,x+.04,x+.35),("300","200","135","100")):
        mesh.inscription(fixed,"Focal length mosaic","up",y+4.875,u,FRONT+7.42,.24,label)
    mesh.side_inscription(fixed,"Focal length mosaic",4.73,FRONT+7.20,1.15,.35,"400",
                          circumferential=True)
    mesh.radial_control(fixed,poses,"Tripod collar lock",FRONT+16.88,224,3.84,5.02,.99,
                        "switch",knurled=True)
    box("Tripod foot coupling",(-1.39,-5.13,15.70),(1.39,-3.94,18.14),"edge")
    for row in range(9):
        lo = -7.40+row*.30
        box("Tripod foot sloped strut",(-1.30,lo,13.30+row*.30),(1.30,lo+.30,16.30+row*.24),"barrel")
    box("Tripod foot pad",(-1.36,-7.70,10.05),(1.36,-7.40,17.86),"collar")
    box("Tripod foot rubber sole",(-1.29,-7.76,9.81),(1.29,-7.70,17.98),"matte")
    mesh.box(front,"Hood index dot",(x-.068,y+4.375,FRONT+.68),(x+.068,y+4.393,FRONT+.82),"white")
    return fixed, front, poses


def model(name, parts, mounted, offset, poses=None):
    import json
    elements = []
    if mounted:
        elements = json.loads((ASSETS/"models/item/nikon_z8.json").read_text(encoding="utf-8"))["elements"]
    body_count = len(elements)
    for i,(part_name,a,b,faces) in enumerate(parts):
        element = {"from":a,"to":b,"faces":mesh.game_faces(part_name,faces)}
        if poses and i in poses:
            element["rotation"] = poses[i].copy()
        elements.append(element)
    for index, element in enumerate(elements):
        shift = (0,0,0) if index < body_count else offset

        def transform(coordinates):
            return [round(8+(c+shift[i]-8)*SCALE,6) for i,c in enumerate(coordinates)]

        element["from"] = transform(element["from"])
        element["to"] = transform(element["to"])
        assert mesh.bounds(element["from"],element["to"]), (name,element)
        if "rotation" in element:
            element["rotation"]["origin"] = transform(element["rotation"]["origin"])
    display = deepcopy(mesh.display(mounted,False))
    icon = (.64 if mounted else .74)
    display["gui"]["scale"] = [icon]*3
    display["gui"]["translation"] = [1,-1,0] if mounted else [0,0,0]
    for context in ("firstperson_righthand","firstperson_lefthand","thirdperson_righthand","thirdperson_lefthand"):
        display[context]["scale"] = [s/SCALE for s in display[context]["scale"]]
    data = {"gui_light":"front","display":display,"elements":elements,"textures":{
        "atlas":"physical_camera:item/nikon_z8","screen":"physical_camera:item/nikon_z8_lcd",
        "lens":"physical_camera:item/nikon_z100_400","glass":"physical_camera:item/front_lens_coating",
        "particle":"physical_camera:item/nikon_z100_400"}}
    mesh.fit_item_displays(data,mounted)
    body.write_json(ASSETS/"models/item"/f"{name}.json",data)
    body.write_json(ASSETS/"items"/f"{name}.json",
                    {"model":{"type":"minecraft:model","model":f"physical_camera:item/{name}"}})
    return elements, body_count


# Digitized axial positions and edge/centre profiles from Nikon's construction diagram.
GLASS = (
    (94,61,57,65,65,"w"),(94,77,66,80,76,"r"),(69,100,84,104,103,"y"),
    (69,104,103,121,109,"w"),(63,126,109,130,129,"r"),
    (53,138,135,148,145,"w"),(53,144,145,163,155,"y"),
    (44,167,175,178,170,"w"),(43,179,170,183,179,"w"),(42,188,184,194,194,"w"),
    (46,315,312,320,320,"y"),(46,328,320,332,330,"y"),(45,342,331,346,344,"y"),
    (42,349,349,354,353,"w"),(37,393,396,399,398,"w"),(37,401,403,413,410,"w"),
    (36,415,411,422,425,"w"),(37,424,425,430,430,"w"),(36,438,432,443,443,"w"),
    (30,453,450,457,455,"w"),(30,456,457,461,464,"w"),
    (32,500,498,506,504,"w"),(31,510,508,515,515,"w"),
    (38,588,587,597,592,"y"),(38,601,595,610,609,"w"),
)


def assembly(elements, body_count):
    parts = diagram.project(elements)
    lens = diagram.project(elements[body_count:])
    # Use the barrel axis, excluding the tripod foot and collar.
    front = max(y for quad in lens for x,y in quad)
    x_coords = [x for quad in lens for x,y in quad if y > front-.20]
    axis = (min(x_coords)+max(x_coords))/2
    front_radius = (max(x_coords)-min(x_coords))/2
    span = LENGTH*SCALE
    zoom = diagram.fit_scale(parts)
    place = diagram.center_on_canvas(parts,zoom,diagram.GLASS_GRID)
    glass = Image.new("RGBA",(diagram.GLASS_GRID,diagram.GLASS_GRID))
    draw = ImageDraw.Draw(glass)
    for radius, a,b,c,d, colour in GLASS:
        def curve(edge, middle, step):
            t = step/64
            z = edge+(middle-edge)*(1-t*t)**.64
            return place(axis+t*radius*front_radius/132,front-(z-46)*span/618)
        surface = [curve(a,b,i) for i in range(-64,65)]+[curve(c,d,i) for i in range(64,-65,-1)]
        diagram.draw_glass(draw,surface,{"w":"#cfdae2","r":"#d95a5a","y":"#edca58"}[colour])
    interior = diagram.mask(lens,place,diagram.GLASS_GRID).filter(ImageFilter.MinFilter(7))
    glass.putalpha(ImageChops.multiply(glass.getchannel("A"),interior))
    outline = diagram.outline(diagram.stroke(diagram.mask(
        parts,diagram.center_on_canvas(parts,zoom,diagram.OUTLINE_GRID),diagram.OUTLINE_GRID)))
    Image.alpha_composite(glass,outline).save(ASSETS/"textures/gui/z8_with_100_400_plan.png")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--editable-dir",type=Path,help="also export both lens endpoints as Blockbench models")
    output = parser.parse_args().editable_dir
    if output is not None:
        output.mkdir(parents=True,exist_ok=True)
    mesh.tile((97,36,127,55),lambda u,v,x,y: (15,22,39) if 1 < x < 28 and 1 < y < 17 else (7,9,13))
    fixed, front, poses = make_parts()
    for focal in (100,400):
        travel = TRAVEL*(focal-100)/300
        parts = fixed+mesh.translated(front,(0,0,-travel))
        offset = (8-mesh.CX,9-mesh.CY,8-(FRONT-travel+FRONT+LENGTH)/2)
        standalone,_ = model(f"nikon_z100_400_{focal}",parts,False,offset,poses)
        if output is not None:
            editable = [(entry[0],element["from"],element["to"],entry[3])
                        for entry,element in zip(parts,standalone)]
            mesh.editable(f"nikon-z100-400-{focal}mm",editable,
                          {i:standalone[i]["rotation"] for i in poses},focal==400,
                          output=output,texture="nikon_z100_400.png")
        elements,count = model(f"nikon_z8_z100_400_{focal}",parts,True,(0,0,-OFFSET),poses)
        if focal == 100:
            assembly(elements,count)
    model("z8_100_400_fixed",fixed,True,(0,0,-OFFSET),poses)
    model("z8_100_400_front",front,False,(0,0,-OFFSET))
    body.write_json(ASSETS/"items/nikkor_z_100_400.json",
                    {"model":{"type":"minecraft:model","model":"physical_camera:item/nikon_z100_400_100"}})
    mesh.ATLAS.save(ASSETS/"textures/item/nikon_z100_400.png")


if __name__ == "__main__":
    main()
