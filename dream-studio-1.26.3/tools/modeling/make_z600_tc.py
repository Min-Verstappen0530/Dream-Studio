"""Generate the Z 600 f/4 exterior and both optical paths from Nikon's references."""

import argparse
from math import ceil, floor, hypot
from pathlib import Path

from PIL import Image, ImageChops, ImageDraw, ImageFilter

import make_assembly_diagram as diagram
import make_z24_120 as mesh
import make_z8 as body
import voxel_profile


LENGTH, DIAMETER = 43.7, 16.5  # Model units are 10 mm before JSON coordinate scaling.
OFFSET = 24.5
FRONT = body.RING_FACE+OFFSET-LENGTH
SCALE = .51
SHELL_GRID = .25
TEXTURE = "nikon_z600_tc.png"
ITEM = "nikkor_z_600_tc"
NAMEPLATE_RADIUS, COLLAR_RADIUS, REAR_RADIUS = 5.64, 5.61, 4.34

# Half-height, front edge/centre, rear edge/centre and glass type, traced in order
# from the supplied cuts. The clear protective glass is the first visible surface.
GLASS = (
    (97,110,104,114,114,"standard"), (93,155,136,156,156,"fluorite"),
    (56,310,297,313,312,"fluorite"), (54,313,312,323,314,"standard"),
    (40,400,396,404,401,"sr"), (40,404,401,413,405,"standard"),
    (39,413,405,417,417,"super_ed"), (35,458,451,457,457,"ed"),
    (23,498,494,502,497,"standard"), (22,510,507,513,509,"standard"),
    (22,513,509,517,516,"sr"), (21,517,516,521,519,"standard"),
    (20,527,524,530,532,"standard"), (20,532,532,536,534,"standard"),
    (26,598,593,603,598,"standard"), (25,603,598,610,608,"standard"),
    (25,613,616,622,619,"ed"), (26,626,623,632,637,"standard"),
    (27,632,637,640,639,"standard"),
)
CONVERTER = (
    (16,544,542,547,546,"standard"),(16,547,546,550,548,"standard"),
    (15,554,552,558,556,"standard"),(15,558,556,562,561,"standard"),
    (15,566,564,570,571,"standard"),(15,574,572,579,578,"standard"),
    (16,579,578,585,586,"ed"),
)
GLASS_COLOURS = {**diagram.GLASS,"fluorite":"#a455b6","sr":"#ec9cba","super_ed":"#d95959"}


def bands(low, high):
    step = SHELL_GRID
    edges = [low,*(i*step for i in range(floor(low/step)+1,ceil(high/step))),high]
    return [(a,b) for a,b in zip(edges,edges[1:]) if b-a > 1e-6]


def make_parts():
    parts, poses = [], {}
    x,y = mesh.CX,mesh.CY

    def ring(name, start, end, radius, material, **options):
        mesh.extrude(parts,name,FRONT+start,FRONT+end,radius,material,**options)

    def box(name, a, b, material, face=None):
        faces = None if face is None else {side:mesh.PALETTE[material] if side == face else None for side in body.FACES}
        mesh.box(parts,name,(x+a[0],y+a[1],FRONT+a[2]),(x+b[0],y+b[1],FRONT+b[2]),material,faces)

    rings = (
        ("Front hood flange",0,1.10,7.89,7.55,"edge",None),
        ("Front hood bayonet lip",1.10,2.56,DIAMETER/2,7.57,"matte",None),
        ("Front name and retaining ring",2.56,3.10,7.86,7.50,"edge",None),
        ("Gold identification band",3.10,3.32,7.69,7.47,"supertele_gold",None),
        ("Front baffle and shell",3.32,4.91,7.57,7.40,"matte","front"),
    )
    profiles = [voxel_profile.rows(r,bore,SHELL_GRID) for _,_,_,r,bore,_,_ in rings]
    profiles.append(voxel_profile.rows(7.42,0,SHELL_GRID))
    for i,(name,start,end,radius,bore,material,ribs) in enumerate(rings):
        ring(name,start,end,radius,material,bore=bore,ribs=ribs,step=SHELL_GRID,
             front_rows=profiles[i-1] if i else None,rear_rows=profiles[i+1])
    mesh.front_element(parts,FRONT+1.54,7.25,GLASS[0],glass_grid=.375)
    ring("Protective glass seat",1.47,1.70,7.64,"black",bore=7.21,step=SHELL_GRID)

    # Stations from the measured fluted cone. Radii use the original quarter-unit lattice.
    front_stations = (
        (4.91,5.07,7.43,"edge"), (5.07,7.34,7.42,"matte"), (7.34,8.45,7.31,"matte"),
        (8.45,9.40,7.10,"matte"), (9.40,10.45,6.86,"matte"),
        (10.45,11.48,6.60,"matte"), (11.48,12.53,6.36,"matte"),
        (12.53,13.61,6.13,"matte"), (13.61,14.66,5.94,"matte"),
        (14.66,15.62,5.79,"matte"), (15.62,16.75,5.70,"matte"),
    )
    spans = [("Tapered front rubber sleeve",start,end,radius,material,"front",None)
             for start,end,radius,material in front_stations]
    spans += [
        ("L-Fn2 button ring",16.75,19.00,5.86,"barrel","focus",None),
        ("Fn ring front seam",19.00,19.21,5.65,"edge",None,None),
        ("Fn ring raised front teeth",19.21,19.89,5.83,"edge","fn_front",None),
        ("Fn ring low teeth",19.89,20.79,5.70,"edge","fn_base",None),
        ("Flush S-line badges",20.79,22.75,5.60,"barrel",None,(-.625,.625,-5.5)),
        ("Control ring",22.75,24.22,5.52,"edge","control",None),
        ("Control ring rear land",24.22,26.29,5.55,"barrel",None,None),
        ("Wide focus ring",26.29,29.01,5.75,"matte","focus",None),
        ("Focus ring end land",29.01,29.55,5.68,"edge",None,None),
        ("Tripod collar and nameplate seat",29.55,33.25,NAMEPLATE_RADIUS,"barrel",None,None),
        ("Tripod collar aft edge",33.25,33.63,COLLAR_RADIUS,"collar",None,None),
        ("Rear housing forward shoulder",33.63,33.94,5.12,"edge",None,None),
        ("Rear housing shoulder",33.94,34.34,4.68,"edge",None,None),
        ("Teleconverter and focus switches housing",34.34,40.16,REAR_RADIUS,"barrel",None,None),
        ("Bayonet shoulder",40.16,40.63,4.04,"edge",None,None),
        ("Drop-in filter holder and mount barrel",40.63,43.55,3.48,"barrel",None,None),
    ]
    mesh.solid_barrel(parts,[(name,FRONT+a,FRONT+b,*profile) for name,a,b,*profile in spans],step=SHELL_GRID)

    def top_face(name, radius, left, right, a, b, material, rise=.008):
        for lo,hi in bands(left,right):
            surface = mesh.shell_half(radius,(lo+hi)/2,SHELL_GRID)
            box(name,(lo,surface,a),(hi,surface+rise,b),material,"up")

    def top_text(label, radius, z, width, colour=None, rise=.014, centre=0):
        span,pixels = mesh.lens_pixels(label)
        unit = width/span
        for col,row,shade in pixels:
            left = centre+(col-span/2)*unit
            top_face(label,radius,left,left+unit,z+row*unit,z+(row+1)*unit,colour or shade,rise)

    def side_pixel(name, side, surface, low, high, start, end, material):
        a,b = (surface-.008,surface) if side < 0 else (surface,surface+.008)
        box(name,(a,low,start),(b,high,end),material,"west" if side < 0 else "east")

    def side_text(label, side, surface, centre, top, width):
        span,pixels = mesh.lens_pixels(label)
        unit = width/span
        for col,row,shade in pixels:
            start = centre-(col-span/2)*unit*side
            end = start-side*unit
            high = top-row*unit
            side_pixel(label,side,surface,high-unit,high,min(start,end),max(start,end),shade)

    def button(name, z, angle, seat, size):
        mesh.radial_control(parts,poses,name+" seat",FRONT+z,angle,seat-.17,seat+.14,size,"edge")
        mesh.radial_control(parts,poses,name,FRONT+z,angle,seat+.02,seat+.24,size*.72,"switch")

    for angle in (0,90,180,270):
        button("L-Fn2",17.85,angle,5.83,.73)
    for side in (-1,1):
        side_text("NIKKOR",side,side*5.50,21.77,1.10,1.50)
        unit = .049
        for row,line in enumerate(mesh.S_BADGE):
            shade = "3" if row < 6 else "2" if row < 17 else "1"
            for col,pixel in enumerate(line):
                if pixel == "#":
                    a = 21.77-(col-len(line)/2)*unit*side
                    b = a-unit*side
                    top = .32-row*unit*.9
                    side_pixel("Silver flush S badge",side,side*5.50,top-unit*.9,top,min(a,b),max(a,b),shade)
        # The two lens-strap eyelets sit on the tripod collar, ahead of the switches.
        low,high = sorted((side*5.44,side*5.92))
        box("Strap eyelet seat",(low,-1.13,30.20),(high,1.31,32.08),"black")
        for z in (30.35,31.80):
            box("Strap eyelet horizontal rim",(low,-1.00,z),(high+.09*max(0,side),1.17,z+.18),"collar")
        a,b = sorted((side*5.89,side*6.46))
        box("Strap eyelet bar",(a,-.74,30.53),(b,1.02,30.77),"edge")

    # Thin plaque across the top of the collar with two white mosaic lines.
    top_face("Nameplate dark inset",NAMEPLATE_RADIUS,-2.65,2.65,30.69,32.86,"edge",.026)
    top_face("Nameplate silver header",NAMEPLATE_RADIUS,-2.65,2.65,30.73,31.50,"metal_dark",.035)
    top_text("NIKKOR",NAMEPLATE_RADIUS,30.92,2.18,"black",.041)
    top_text("Z 600mm 1:4 TC VR S",NAMEPLATE_RADIUS,31.62,4.08,rise=.038)
    top_text("MADE IN JAPAN",NAMEPLATE_RADIUS,32.03,1.73,rise=.038)
    for a in (-2.52,2.38):
        for b in (30.35,32.10):
            top_face("Nameplate screw",NAMEPLATE_RADIUS,a,a+.11,b,b+.11,"switch",.043)
    top_text("600/4 S",REAR_RADIUS,37.10,2.54)
    top_text("Teleconverter Built-in",REAR_RADIUS,37.71,2.78,"supertele_gold")
    top_text("FRONT",3.48,41.27,.65,rise=.129)
    for lo,hi in bands(-2.85,2.85):
        surface = mesh.shell_half(3.56,(lo+hi)/2,SHELL_GRID)
        box("Curved drop-in filter lid",(lo,surface-.17,40.87),(hi,surface+.21,42.33),"edge")
    box("Filter holder finger pocket",(-.70,3.52,41.02),(.76,3.79,42.10),"black")
    box("Folding filter holder pull tab",(-.09,3.69,41.02),(1.16,3.82,42.16),"switch")
    top_face("White mounting index",3.48,-.079,.079,43.03,43.19,"white")

    button("L-Fn",36.63,180,4.29,.62)
    side_text("L-Fn",-1,-4.375,36.62,.97,.72)
    box("Left dual switch inset",(-4.52,-1.56,38.18),(-4.06,1.72,40.10),"black")
    for top,bottom,labels in ((.92,.37,("A","M")),(-.19,-.87,("FULL","∞-10m"))):
        box("Left switch guide",(-4.58,bottom,38.34),(-4.43,top,39.94),"edge")
        box("Left switch slider",(-4.69,bottom+.06,38.47),(-4.48,top-.06,39.46),"switch")
        for z,label in zip((38.65,39.62),labels):
            side_text(label,-1,-4.52,z,top+.30,.30 if len(label)==1 else .72)

    # The TC module and switch are on the operator's right. Embed the curved housing
    # into the barrel and seat the lever between the two labelled stops.
    crown = (
        (-3.4,-2.8,3.92,37.65),(-2.8,-2.4,4.43,39.98),(-2.4,-1.9,5.10,37.77),
        (-1.9,-1.4,5.69,37.49),(-1.4,-.9,6.11,37.44),(-.9,-.4,6.36,37.43),
        (-.4,.42,6.43,37.41),(.42,.9,6.37,37.47),(.9,1.38,6.07,37.54),
        (1.38,1.86,5.80,37.54),(1.86,2.32,5.34,39.98),(2.32,2.79,4.71,37.68),
        (2.79,3.26,3.84,37.67),
    )
    for lo,hi,outer,end in crown:
        box("Stepped TC crown",(2.83,lo,33.76),(outer,hi,end),"barrel")
        box("TC shoulder entrance",(2.83,lo,33.31),(outer-.23,hi,33.76),"edge")
    for lo,hi,outer in ((-2.8,-2.38,3.62),(1.88,2.34,4.13)):
        box("TC slot wing",(3.08,lo,37.72),(outer,hi,39.98),"edge")
    box("Right-hand TC lever guide",(4.10,-1.88,37.56),(4.66,1.86,39.86),"edge")
    box("Right-hand TC lever recess",(4.66,-1.69,37.73),(4.703,1.67,39.64),"black")
    side_text("1x",1,4.704,38.68,1.61,.58)
    side_text("1.4x",1,4.705,38.68,-1.36,.77)
    side_text("Nikon",1,6.43,35.66,.25,1.88)
    side_text("MEMORY",1,5.69,35.77,-1.64,1.02)
    side_text("SET",1,5.69,35.74,-1.76,.44)
    button("Memory set",36.72,337.5,5.72,.54)

    mesh.radial_control(parts,poses,"Tangent tripod lock knob",FRONT+30.97,215,4.97,6.75,1.12,"switch",knurled=True)
    box("Tripod foot coupling",(-1.68,-7.27,29.89),(1.68,-4.91,33.10),"edge")
    for i in range(11):
        low = -9.42+i*.25
        # The strut tapers rearward and continues into the collar without a gap.
        front = 28.30+1.71*(i/10)**.59
        rear = 32.00+1.01*(i/10)**.83
        box("Tripod foot sloped strut",(-1.39,low,front),(1.39,low+.25,rear),"barrel")
    box("Tripod foot pad",(-1.68,-9.73,21.58),(1.68,-9.42,32.82),"edge")
    box("Tripod foot sole",(-1.49,-9.80,21.42),(1.49,-9.73,32.54),"matte")
    mesh.rear_mount(parts,body.RING_FACE+OFFSET,3.48,2.01)

    levers = []
    for engaged in (False,True):
        start = len(parts)
        h = -.93 if engaged else .74
        box("TC switch lever",(4.70,h-.29,37.74),(5.12,h+.29,39.51),"switch")
        box("TC lock release",(5.12,h-.19,38.28),(5.24,h+.19,39.34),"edge")
        side_text("LOCK",1,5.24,38.84,h+.14,.66)
        levers.append(parts[start:])
        del parts[start:]
    return parts,poses,levers


def transform(values, offset):
    return [round(8+(value+shift-8)*SCALE,6) for value,shift in zip(values,offset)]


def write_model(name, parts, poses, mounted, *, write_assets=True):
    offset = (0,0,-OFFSET) if mounted else (8-mesh.CX,8.5-mesh.CY,8-FRONT-LENGTH/2)
    elements = diagram.load_model("nikon_z8") if mounted else []
    for element in elements:
        element["from"] = transform(element["from"],(0,0,0))
        element["to"] = transform(element["to"],(0,0,0))
        if "rotation" in element:
            element["rotation"]["origin"] = transform(element["rotation"]["origin"],(0,0,0))
    for i,(label,a,b,faces) in enumerate(parts):
        element = {"from":transform(a,offset),"to":transform(b,offset),"faces":mesh.game_faces(label,faces)}
        assert mesh.bounds(element["from"],element["to"]),(name,label,element)
        if i in poses:
            element["rotation"] = {**poses[i],"origin":transform(poses[i]["origin"],offset)}
        elements.append(element)
    asset = f"physical_camera:item/{Path(TEXTURE).stem}"
    display = mesh.display(mounted,False)
    display["gui"] = body.fit_display(elements,[24,150,0] if mounted else [20,233,0],14.5)
    display["ground"] = body.fit_display(elements,[0,0,0],8.0)
    for mode in ("firstperson_righthand","firstperson_lefthand","thirdperson_righthand","thirdperson_lefthand"):
        display[mode]["scale"] = [v/SCALE for v in display[mode]["scale"]]
    model = {"gui_light":"front","display":display,"elements":elements,"textures":{
        "atlas":"physical_camera:item/nikon_z8","screen":"physical_camera:item/nikon_z8_lcd",
        "lens":asset,"glass":"physical_camera:item/front_lens_coating","particle":asset}}
    mesh.fit_item_displays(model,mounted)
    base = body.ASSETS
    if write_assets:
        body.write_json(base/"models/item"/f"{name}.json",model)
        body.write_json(base/"items"/f"{name}.json",{"model":{"type":"minecraft:model","model":f"physical_camera:item/{name}"}})
    return model


def mounted_models(parts, poses, levers):
    base = body.ASSETS
    shared = "nikon_z8_z600_barrel"
    model = write_model(shared,parts,poses,True,write_assets=False)
    body.write_json(base/"models/item"/f"{shared}.json",model)
    for i,focal in enumerate((600,840)):
        switch = f"z600_switch_{focal}"
        elements = [{"from":transform(a,(0,0,-OFFSET)),"to":transform(b,(0,0,-OFFSET)),
                     "faces":mesh.game_faces(label,faces)} for label,a,b,faces in levers[i]]
        body.write_json(base/"models/item"/f"{switch}.json",{**model,"elements":elements})
        body.write_json(base/"items"/f"nikon_z8_z600_{focal}.json",{"model":{"type":"minecraft:composite","models":[
            {"type":"minecraft:model","model":f"physical_camera:item/{key}"} for key in (shared,switch)]}})
        assembly(model["elements"]+elements,i == 1)


def assembly(elements, engaged):
    sections = diagram.project(elements)
    lens = diagram.project(elements[len(body.elements):])
    scale = diagram.fit_scale(sections)
    place = diagram.center_on_canvas(sections,scale,diagram.GLASS_GRID)
    glass = Image.new("RGBA",(diagram.GLASS_GRID,diagram.GLASS_GRID))
    painter = ImageDraw.Draw(glass)
    front = -transform((mesh.CX,mesh.CY,FRONT),(0,0,-OFFSET))[2]
    axis = -transform((mesh.CX,mesh.CY,FRONT),(0,0,-OFFSET))[0]
    for height,a,b,c,d,material in sorted(GLASS+(CONVERTER if engaged else ()),key=lambda element:element[1]):
        def surface(edge,centre,step):
            t = step/64
            z = edge+(centre-edge)*(1-t*t)**.64
            return place(axis+t*height*SCALE*7.70/97,front-(z-93)*LENGTH*SCALE/590)
        points = [surface(a,b,i) for i in range(-64,65)]+[surface(c,d,i) for i in range(64,-65,-1)]
        painter.polygon(points,fill=GLASS_COLOURS[material])
        painter.line(points+points[:1],fill="#232a30",width=1)
    interior = diagram.mask(lens,place,diagram.GLASS_GRID).filter(ImageFilter.MinFilter(5))
    glass.putalpha(ImageChops.multiply(glass.getchannel("A"),interior))
    outline = diagram.outline(diagram.stroke(diagram.mask(
        sections,diagram.center_on_canvas(sections,scale,diagram.OUTLINE_GRID),diagram.OUTLINE_GRID)))
    Image.alpha_composite(glass,outline).save(body.ASSETS/"textures/gui"/f"z8_with_{840 if engaged else 600}_plan.png")


def front_coating(u,v,_x,_y):
    x,y = 2*u-1,2*v-1
    distance = hypot(x,y)
    arc = max(0,1-abs(hypot(x-.27,(y+.16)*.84)-.73)/.20)*max(0,1-abs(y+.23)/1.34)
    glow = max(0,1-hypot((x-.17)*1.02,(y-.29)*1.43))
    shade = max(0,1-distance)
    return tuple(round(value/4)*4 for value in (17+48*arc+69*glow+10*shade,
                                               24+57*arc+82*glow+17*shade,
                                               19+28*arc+33*glow+10*shade))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--editable-dir",type=Path)
    editable = parser.parse_args().editable_dir
    mesh.swatch("supertele_gold","#d9aa29")
    mesh.RIBS["front"] = 112
    mesh.RIBS.update({"fn_front": 80, "fn_base": 80})
    for kind,levels in (("fn_front",(26,46,53)),("fn_base",(29,34,37))):
        for i,value in enumerate(levels):
            mesh.swatch(f"{kind}{i}",(value,value+2,value+4))
    for i,value in enumerate((30,38,46)):
        mesh.swatch(f"front{i}",(value,value+2,value+4))
    mesh.tile(mesh.FRONT_GLASS,front_coating)
    mesh.ATLAS.save(body.ASSETS/"textures/item"/TEXTURE)
    parts,poses,levers = make_parts()
    mounted_models(parts,poses,levers)
    for i,focal in enumerate((600,840)):
        with_lever = parts+levers[i]
        if i == 0 or editable:
            model = write_model(ITEM,with_lever,poses,False,write_assets=i == 0)["elements"]
        if editable:
            editable.mkdir(parents=True,exist_ok=True)
            blocks = [(part[0],element["from"],element["to"],part[3]) for part,element in zip(with_lever,model)]
            rotations = {index:model[index]["rotation"] for index in poses}
            mesh.editable(f"nikon-z600-tc-{focal}mm",blocks,rotations,output=editable,texture=TEXTURE)
            if i == 0:
                blocks,atlas = mesh.preview_assets(blocks)
                for name,view in (("front",(-.65,.46,-1)),("top",(.001,1,.05)),
                                  ("left",(-1,.05,-.15)),("right",(1,.05,.16)),("rear",(.62,.38,1))):
                    body.render(view,1152,900,36,(29,33,39),centre=(8,8,8),parts=blocks,poses=rotations,
                                textures=[(0,atlas)]).save(editable/f"z600-{name}.png")


if __name__ == "__main__":
    main()
