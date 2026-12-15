"""Export X2D II and XCD zoom models from the referenced physical dimensions."""
import argparse
from math import atan2, ceil, cos, floor, pi, radians, sin, sqrt
from pathlib import Path
from shutil import copyfile

from PIL import Image, ImageChops, ImageDraw, ImageFilter, ImageFont
import make_assembly_diagram as diagram
from make_z14_24 import render_item
import make_z24_120 as mesh
import make_z8 as body
from make_assembly_previews import load as load_preview
import voxel_profile

BODY = "hasselblad_x2d_ii"
LENS = "hasselblad_xcd_35_100e"
SET = "hasselblad_x2d_ii_xcd35_100"
FIXED = "x2d_ii_xcd_fixed"
FRONT = "x2d_ii_xcd_front"
TEXTURE = "hasselblad_x2d_xcd.png"
X, Y, FLANGE = 10.27, 6.92, 7.20
SENSOR_DEPTH = 1.814
THROAT, RING = 3.05, 3.83
mesh.CX, mesh.CY = X, Y
GRIP_TILE = (92,82,124,122)
SENSOR_TILE = (5,30,63,74)
XCD_KNURL_TILE = (72,32,78,39)
BODY_STEP = .25
BOTTOM, TOP = 2.53, 13.13
LEFT, RIGHT = .575, 15.425
GRIP_NOSE, REAR_LIMIT = 5.88, 13.38
TOP_JOIN, BOTTOM_JOIN = 12.40, 13.03
# Front-to-rear scanlines in the two supplied image crops. The bottom
# photograph is seen from the opposite side of the horizontal plane.
TOP_GRIP_ROWS = (
    (88,307,318),(93,279,343),(104,257,365),(120,244,386),
    (143,232,400),(165,225,409),(183,222,413),(202,219,415),
    (209,210,416),(216,183,416),(228,125,417),(248,114,417),
    (290,114,417),(344,114,418),(400,114,417),(414,114,415),
    (414.1,225,415),(418,245,414),(427,264,412),(446,283,404),
    (463,294,397),(476,307,385),(486,325,369),(491,335,359),(493,343,352),
)
BOTTOM_GRIP_ROWS = (
    (795,496,520),(789,465,552),(779,447,574),(762,427,598),
    (740,406,620),(713,390,638),(682,379,647),(644,369,652),
    (602,359,654),(569,350,656),(544,334,657),(526,305,657),
    (514,271,658),(503,247,658),(456,247,658),(398,247,658),
    (346,247,657),(311,247,651),(276,247,634),(275.9,309,634),
    (262,328,620),(241,394,593),(226,424,559),(219,490,527),
)
BATTERY_ROWS = (
    (727,490,520),(718,458,551),(698,427,578),(670,408,606),
    (635,394,623),(590,385,631),(535,385,635),(455,386,635),
    (381,389,634),(340,399,625),(310,413,608),(283,440,587),
    (263,471,559),(253,498,532),
)
LATCH_ROWS = (
    (501,200,332),(492,169,350),(477,158,360),(456,158,357),
    (432,165,340),(405,177,319),(379,194,296),(353,215,273),(338,237,256),
)


def top_x(pixel):
    return .81+(418-pixel)*7.50/405


def top_z(pixel):
    if pixel >= 414:
        return TOP_JOIN+(REAR_LIMIT-TOP_JOIN)*(pixel-414)/(493-414)
    if pixel > 385:
        last_control = GRIP_NOSE+(385-88)*7.50/405
        return last_control+(TOP_JOIN-last_control)*(pixel-385)/(414-385)
    return GRIP_NOSE+(pixel-88)*7.50/405


def base_x(pixel):
    return .81+(658-pixel)*7.50/576


def base_z(pixel):
    if pixel <= 276:
        return BOTTOM_JOIN+(REAR_LIMIT-BOTTOM_JOIN)*(276-pixel)/(276-219)
    if pixel < 346:
        first = GRIP_NOSE+(795-346)*7.50/576
        return first+(BOTTOM_JOIN-first)*(346-pixel)/(346-276)
    return GRIP_NOSE+(795-pixel)*7.50/576


def traced_points(rows,x,z):
    return tuple((z(row),x(right),x(left)) for row,left,right in rows)


TOP_GRIP = traced_points(TOP_GRIP_ROWS,top_x,top_z)
BOTTOM_GRIP = traced_points(BOTTOM_GRIP_ROWS,base_x,base_z)
BATTERY = traced_points(BATTERY_ROWS,base_x,base_z)
LATCH = traced_points(LATCH_ROWS,base_x,base_z)

for name, colour in {
    "gray_aluminium":"#535459","shoulder":"#606166","chassis":"#37383c",
    "orange":"#ed8417","orange_glint":"#ffb040","rubber":"#232427",
    "display_glass":"#121b25","ir_glass":"#1b403a","sensor_rim":"#263138",
    "mount_steel":"#b6b9bb","steel_shadow":"#666a70","etch":"#a2a3a7",
    "lidar":"#242926","blue_window":"#1a273b","mount_red":"#aa2b32",
    "xcd_metal":"#2e2e30","xcd_shoulder":"#38383a","xcd_rubber":"#2b2b2e",
    "xcd_seal":"#1a1a1c","xcd_thread":"#242427",
}.items():
    mesh.swatch(name,colour)


def box(parts,name,a,b,material,face=None):
    faces = None if face is None else {side:mesh.PALETTE[material] if side == face else None for side in body.FACES}
    mesh.box(parts,name,a,b,material,faces)


def volume(parts,name,x0,y0,x1,y1,z0,z1,material):
    box(parts,name,(x0,y0,z0),(x1,y1,z1),material)


def plate(parts,name,x0,y0,x1,y1,z0,z1,corner,material):
    """Stepped rounded front/back silhouette with four chamfered corners."""
    for inset,bottom,top in ((corner,y0,y0+corner*.38),(.38*corner,y0+corner*.38,y0+corner),
                             (0,y0+corner,y1-corner),(.38*corner,y1-corner,y1-corner*.38),
                             (corner,y1-corner*.38,y1)):
        if name in ("Front grip","Rear thumb grip"):
            faces = {side:GRIP_TILE for side in ("north","south","west","east")}
            mesh.box(parts,name,(x0+inset,bottom,z0),(x1-inset,top,z1),material,faces)
        else:
            volume(parts,name,x0+inset,bottom,x1-inset,top,z0,z1,material)


def disc(parts,name,x,y,z0,z1,radius,material):
    for a,b,lo,hi,*_ in body.stepped_profile(radius,step=min(.07,radius/2)):
        box(parts,name,(x+a,y+lo,z0),(x+b,y+hi,z1),material)


def mount_contacts(parts,z,reverse=False):
    for i in range(9):
        a = radians(-118+7*i)
        x,y = X+2.63*cos(a),Y+2.63*sin(a)
        box(parts,"Gold X-mount contact",(x-.055,y-.051,z),(x+.055,y+.051,z+.043),"gold")
    for angle in (54,121,193,270,347) if not reverse else (32,153,268):
        a = radians(angle)
        x,y = X+3.42*cos(a),Y+3.42*sin(a)
        start = z if reverse else FLANGE-.018
        disc(parts,"Recessed mount screw",x,y,start,start+.022,.112,"steel_shadow")
        if not reverse:
            volume(parts,"Phillips screw slot",x-.052,y-.011,x+.052,y+.011,start-.005,start,"black")
            volume(parts,"Phillips screw slot",x-.012,y-.050,x+.012,y+.050,start-.006,start-.001,"black")


def rounded_inset(row, low, high, radius):
    distance = max(0,low+radius-row,row-high+radius)
    return radius-sqrt(max(0,radius*radius-distance*distance))


def skin(parts,name,x0,y0,x1,y1,z0,z1,corner,material,*,hole=0,texture=None):
    """Loft a rounded XY face, with an optional real through-hole."""
    n = ceil((y1-y0)/BODY_STEP)
    for i in range(n):
        a,b = y0+(y1-y0)*i/n,y0+(y1-y0)*(i+1)/n
        mid = (a+b)/2
        offset = rounded_inset(mid,y0,y1,corner)
        half = sqrt(max(0,hole*hole-(mid-Y)**2))
        spans = ((x0+offset,X-half),(X+half,x1-offset)) if half else ((x0+offset,x1-offset),)
        for left,right in spans:
            if left >= right:
                continue
            uv = None
            if texture is not None:
                uv = {face:body.crop(texture,0,1-(b-y0)/(y1-y0),1,1-(a-y0)/(y1-y0))
                      for face in ("north","south","west","east")}
            mesh.box(parts,name,(left,a,z0),(right,b,z1),material,uv)


def top_disc(parts,name,x,z,y0,y1,radius,material,bore=0,face="up"):
    for a,b,lo,hi,faces in voxel_profile.boundary(radius,bore,.055):
        sides = {face:mesh.PALETTE[material]}
        sides.update({world:mesh.PALETTE[material] for local,world in
                      (("west","west"),("east","east"),("down","north"),("up","south")) if faces[local]})
        mesh.box(parts,name,(x+a,y0,z+lo),(x+b,y1,z+hi),material,
                 {face:sides.get(face) for face in body.FACES})


def span_at(profile,z):
    if z <= profile[0][0]:
        return profile[0][1:]
    for (a,l,r),(b,L,R) in zip(profile,profile[1:]):
        if z <= b:
            weight = (z-a)/(b-a)
            return l+(L-l)*weight,r+(R-r)*weight
    return profile[-1][1:]


def grip_span(z,mix,inset):
    bottom,top = span_at(BOTTOM_GRIP,z),span_at(TOP_GRIP,z)
    left,right = (a+(b-a)*mix for a,b in zip(bottom,top))
    return left+inset,right-inset


def loft_grip(parts,name,y0,y1,mix,material,*,inset=0,leather=False):
    grid = {GRIP_NOSE+j*BODY_STEP for j in range(round((REAR_LIMIT-GRIP_NOSE)/BODY_STEP)+1)}
    # Keep the traced straight edges exact and subdivide the rounded tips.
    tips = {GRIP_NOSE+BODY_STEP*k for k in (.25,.5)} | {REAR_LIMIT-BODY_STEP*k for k in (.25,.5)}
    slices = sorted(grid | tips | {TOP_JOIN,BOTTOM_JOIN})
    for z0,z1 in zip(slices,slices[1:]):
        left,right = grip_span((z0+z1)/2,mix,inset)
        if left >= right:
            continue
        uv = None
        if leather:
            low,high = (z0-GRIP_NOSE)/7.5,(z1-GRIP_NOSE)/7.5
            bottom,top = 1-(y1-3.05)/6.84,1-(y0-3.05)/6.84
            edge = body.crop(GRIP_TILE,low,bottom,high,top)
            across = body.crop(GRIP_TILE,max(0,(left-.79)/5.5),bottom,min(1,(right-.79)/5.5),top)
            uv = {"west":edge,"east":edge,"north":across,"south":across}
        mesh.box(parts,name,(left,y0,z0),(right,y1,z1),material,uv)


def grip_face_depth(x,mix,back=False):
    # Place the controls on the traced shell instead of a separate ellipse.
    count = 150
    indexes = range(count,-1,-1) if back else range(count+1)
    for i in indexes:
        z = GRIP_NOSE+(REAR_LIMIT-GRIP_NOSE)*i/count
        left,right = grip_span(z,mix,0)
        if left <= x <= right:
            return z
    raise ValueError(f"Control x={x} lies outside the grip")


def front_dial(parts):
    for i in range(20):
        x = 1.66+i*.104
        z = grip_face_depth(x+.052,.96)
        volume(parts,"Curved front dial pocket",x,10.08,x+.104,10.55,max(GRIP_NOSE,z-.07),z+.10,"black")
        volume(parts,"Front dial knurl",x+.026,10.15,x+.079,10.46,max(GRIP_NOSE,z-.096),
               max(GRIP_NOSE+.014,z-.055),"steel_shadow" if i%3==0 else "matte")


def bottom_insert(parts,profile,name,base,material):
    for a,b in zip(profile,profile[1:]):
        count=ceil((b[0]-a[0])/.08)
        for i in range(count):
            z0,z1=(a[0]+(b[0]-a[0])*j/count for j in (i,i+1))
            left,right=span_at(profile,(z0+z1)/2)
            mesh.box(parts,name,(left,base,z0),(right,base+.017,z1),material,
                     {face:mesh.PALETTE[material] if face=="down" else None for face in body.FACES})


def battery_cover(parts):
    bottom_insert(parts,BATTERY,"Inset battery door",BOTTOM,"black")
    bottom_insert(parts,LATCH,"Traced latch pocket",BOTTOM+.008,"black")
    volume(parts,"Battery release tab",base_x(339),BOTTOM,base_x(174),BOTTOM+.013,base_z(486),base_z(436),"edge")
    for i in range(4):
        z=base_z(475)+i*.108
        volume(parts,"Latch finger ribs",base_x(275),BOTTOM,base_x(181),BOTTOM+.009,z,z+.025,"steel_shadow")

def centre_chamber(parts):
    sensor_plane = FLANGE+SENSOR_DEPTH
    # Flange, tapered collar, and register step. The bright ring is 76.6 mm
    # across before the discrete silhouette, with a smaller inner register.
    for start,end,outer,inner,material,name in (
        (7.20,7.31,RING,3.27,"mount_steel","Brushed X bayonet"),
        (7.31,7.41,3.87,3.23,"steel_shadow","Bayonet bevel"),
        (7.41,7.58,3.94,3.19,"black","Collar lip"),
        (7.58,7.78,4.00,3.17,"chassis","Collar front shoulder"),
        (7.78,7.99,4.10,3.12,"chassis","Collar taper"),
        (7.99,8.20,4.19,THROAT,"chassis","Collar base"),
        (8.20,8.43,3.54,THROAT,"matte","Recessed throat"),
    ):
        mesh.extrude(parts,name,start,end,outer,material,bore=inner,step=.09)
    # Narrow cast shelves follow the circular throat into a rectangular gate.
    for i,(half_w,half_h,start,end,material) in enumerate((
            (2.57,2.10,8.43,8.58,"black"),(2.42,1.90,8.58,8.74,"tube_inner"),
            (2.32,1.76,8.74,8.97,"matte"),(2.22,1.67,8.97,sensor_plane,"sensor_rim"))):
        frame_w,frame_h = 3.15,3.16
        for l,b,r,t in ((-frame_w,-frame_h,-half_w,frame_h),(half_w,-frame_h,frame_w,frame_h),
                        (-half_w,-frame_h,half_w,-half_h),(-half_w,half_h,half_w,frame_h)):
            volume(parts,f"Sensor throat step {i+1}",X+l,Y+b,X+r,Y+t,start,end,material)
    mesh.box(parts,"43.8 × 32.9 mm CMOS · Z 8 texture",
             (X-2.19,Y-1.645,sensor_plane),(X+2.19,Y+1.645,sensor_plane+.038),"black",
             {face:SENSOR_TILE if face=="north" else None for face in body.FACES})

    for i in range(9):
        angle = radians(-110+i*5)
        x,y = X+2.72*cos(angle),Y+2.72*sin(angle)
        disc(parts,"X-contact rail",x,y,7.956,8.16,.11,"black")
        disc(parts,"Gold X-mount contact",x,y,7.921,7.975,.049,"gold")
    for angle in (62,118,197,270,343):
        t = radians(angle)
        x,y = X+3.56*cos(t),Y+3.56*sin(t)
        disc(parts,"Bayonet socket",x,y,FLANGE-.012,FLANGE+.006,.117,"steel_shadow")
        disc(parts,"Flush silver screw",x,y,FLANGE-.014,FLANGE+.002,.077,"mount_steel")
        volume(parts,"Phillips recess",x-.050,y-.012,x+.050,y+.012,FLANGE-.017,FLANGE-.014,"black")
        volume(parts,"Phillips recess",x-.012,y-.050,x+.012,y+.050,FLANGE-.018,FLANGE-.014,"black")
    disc(parts,"Lens index",X,Y+3.13,7.405,7.448,.095,"mount_red")
    disc(parts,"Lens locking pin",X+2.61,Y-2.24,7.174,7.224,.077,"steel_shadow")


def body_parts():
    parts = []
    # Image 8 front landmarks at the 148.5 × 106 mm scale: mount axis at
    # 65% of the shell width, main faceplate starts at 34%, shoe centered on X.
    skin(parts,"Machined main chassis",5.10,BOTTOM+.020,15.22,11.40,9.07,12.61,.45,"chassis")
    skin(parts,"Rear edge bevel",5.13,BOTTOM+.04,15.14,11.35,12.61,12.74,.46,"gray_aluminium")
    skin(parts,"Front machined shell",4.55,BOTTOM+.16,15.06,11.47,8.30,9.07,.57,"gray_aluminium",hole=3.16)
    skin(parts,"Front insert shadow",5.43,2.89,15.04,11.17,8.22,8.30,.61,"black",hole=3.17)
    skin(parts,"Rounded front mount panel",5.49,2.96,14.98,11.10,8.15,8.22,.57,"chassis",hole=3.18)
    centre_chamber(parts)

    # Fill the narrow bridge into the handle independently of the two end caps.
    volume(parts,"Grip-to-chassis web",4.40,BOTTOM+.045,5.40,11.38,8.28,11.77,"chassis")
    volume(parts,"Straight upper neck edge",4.38,11.13,7.10,11.44,11.74,TOP_JOIN,"gray_aluminium")
    volume(parts,"Straight rear base edge",3.11,BOTTOM+.021,14.95,2.83,12.37,BOTTOM_JOIN,"gray_aluminium")
    loft_grip(parts,"Traced lower plate",BOTTOM+.021,2.83,0,"gray_aluminium")
    loft_grip(parts,"Lower bevel",2.83,3.05,.026,"chassis",inset=.035)
    layers = ceil(6.84/(2*BODY_STEP))
    for i in range(layers):
        low,high=3.05+6.84*i/layers,3.05+6.84*(i+1)/layers
        t=(i+.5)/layers
        loft_grip(parts,"Leather grip",low,high,t*t*(3-2*t),"rubber",inset=.066,leather=True)
    loft_grip(parts,"Grip dial shoulder",9.89,11.13,.96,"chassis")
    skin(parts,"Face beside the front dial",3.98,9.91,5.67,11.20,8.28,9.05,.16,"chassis")
    loft_grip(parts,"Traced upper plate",11.13,11.44,1,"gray_aluminium")
    volume(parts,"Front finger scallop",4.70,3.12,5.30,9.77,8.24,9.03,"edge")
    volume(parts,"Upper grip seam",4.77,9.70,5.48,9.754,8.16,8.22,"black")
    front_dial(parts)
    skin(parts,"LiDAR dark surround",4.36,9.99,5.61,10.94,8.228,8.31,.13,"black")
    skin(parts,"LiDAR glass",4.44,10.07,5.53,10.86,8.20,8.227,.12,"lidar")
    for x,material in ((6.38,"blue_window"),(14.21,"lidar")):
        disc(parts,"Round auxiliary window surround",x,10.47,8.112,8.163,.33,"black")
        disc(parts,"Round auxiliary window",x,10.47,8.106,8.133,.263,material)
    for x,radius,material in ((6.46,.295,"rubber"),(14.12,.41,"mount_steel")):
        disc(parts,"Lower front button well",x,3.80,8.086,8.155,radius+.08,"black")
        disc(parts,"Lower front button",x,3.80,8.01,8.102,radius,material)
        disc(parts,"Lower front button cap",x,3.80,7.978,8.015,radius*.64,
             "steel_shadow" if material=="mount_steel" else "chassis")

    # Wide, shallow viewfinder bridge and its bevel, independent of the eyecup.
    h=1.11
    for i in range(11):
        t=i/11
        a=11.41+h*t
        b=11.41+h*(i+1)/11
        left=6.10+.92*(t*t*(3-2*t))
        right=15.07-1.49*(t*t*(3-2*t))
        depth=8.30+.71*t
        volume(parts,"Lofted EVF bridge",left,a,right,b,depth,12.53,"shoulder")
        volume(parts,"EVF bridge bevel tread",left,a,right,b,depth-.024,depth,"gray_aluminium")
    volume(parts,"Shoe pedestal",7.61,12.51,13.02,12.70,9.63,11.83,"chassis")
    volume(parts,"Hot shoe",9.03,12.695,11.56,12.96,9.65,11.58,"edge")
    for x in (9.15,11.18):
        volume(parts,"Hot-shoe guide rail",x,12.96,x+.27,TOP,9.75,11.48,"steel_shadow")
    volume(parts,"Hot-shoe cover",9.44,12.94,11.15,13.029,9.86,11.51,"gray_aluminium")

    top_disc(parts,"Shutter recess",top_x(309),top_z(162),11.405,11.489,.72,"black")
    for i,radius in enumerate((.58,.52,.41,.26)):
        top_disc(parts,"Orange shutter crown",top_x(309),top_z(162),11.486+i*.046,11.534+i*.046,
                 radius,"orange_glint" if i==3 else "orange")
    for x,z,radius,label in ((top_x(348),top_z(437),.34,"Power"),(top_x(223),top_z(274),.34,"ISO WB"),(top_x(161),top_z(274),.34,"M")):
        top_disc(parts,label+" key well",x,z,11.40,11.463,radius,"black")
        top_disc(parts,label+" key",x,z,11.459,11.503,radius*.72,"gray_aluminium")
    mesh.box(parts,"Top TFT black bezel",(top_x(397),11.437,top_z(249)),(top_x(262),11.481,top_z(385)),"black")
    mesh.box(parts,"Top status glass",(top_x(391),11.481,top_z(256)),(top_x(268),11.493,top_z(378)),"display_glass")
    mesh.inscription(parts,"Top X2D II marking","up",11.442,4.14,top_z(363),1.31,"X2D II")

    # Rear image: the OLED occupies the broad flat section and the controls
    # run in a slender vertical strip between the glass and the thumb grip.
    skin(parts,"Rear monitor hinge base",5.03,2.80,14.97,10.03,12.70,12.80,.36,"chassis")
    skin(parts,"Tilting OLED monitor frame",5.08,2.85,14.92,9.98,12.82,12.99,.29,"black")
    skin(parts,"3.6-inch inactive OLED",6.26,3.44,14.41,9.56,12.989,13.028,.14,"display_glass")
    for i,y in enumerate((3.74,5.23,6.72,8.22)):
        skin(parts,"Rear monitor key",5.38,y,5.85,y+1.01,12.975,13.06,.11,"gray_aluminium")
        volume(parts,"Rear monitor key index",5.58,y+.45,5.66,y+.54,13.06,13.069,"etch")
    for name,x,y,r in (("Thumb joystick",4.30,8.18,.49),("Rear function key",4.33,6.08,.40),
                      ("AE-L",6.45,10.82,.37),("AF-D",5.38,10.82,.37)):
        seat = max(12.75,min(13.04,grip_face_depth(x-r*.30,.72,back=True)-.04)) if x<5 else 12.75
        disc(parts,name+" collar",x,y,seat,seat+.16,r,"black")
        disc(parts,name,x,y,seat+.15,seat+.25,r*.75,"chassis")
        if name=="Thumb joystick":
            for k in range(3):
                disc(parts,"Joystick ridges",x,y,seat+.247+k*.025,seat+.276+k*.025,r*(.63-.12*k),
                     "gray_aluminium" if k%2==0 else "steel_shadow")
    for i in range(16):
        x=1.03+i*.119
        z = grip_face_depth(x+.054,.96,back=True)
        volume(parts,"Curved rear dial pocket",x,10.38,x+.119,10.84,z-.12,min(z+.02,REAR_LIMIT),"black")
        volume(parts,"Rear dial knurl",x+.029,10.48,x+.086,10.78,z-.015,min(z+.065,REAR_LIMIT),
               "steel_shadow" if i%3==0 else "matte")
    for x in (13.37,13.56,13.75,13.94):
        for y in (10.58,10.76):
            disc(parts,"Speaker perforation",x,y,12.735,12.752,.046,"black")

    skin(parts,"Eyecup base",7.41,10.04,13.03,12.82,12.50,12.87,.46,"rubber")
    # The rubber face carries a recessed lens and its eye detector.
    volume(parts,"Eyecup dark optical pane",9.02,10.76,11.33,12.25,12.859,12.883,"display_glass")
    for x0,y0,x1,y1 in ((7.61,10.18,9.02,12.66),(11.33,10.18,12.84,12.66),
                        (9.02,10.18,11.33,10.76),(9.02,12.25,11.33,12.66)):
        skin(parts,"Raised eyecup surround",x0,y0,x1,y1,12.87,REAR_LIMIT,.13,"rubber")
    skin(parts,"Eye proximity window",8.08,11.08,8.54,11.96,13.367,REAR_LIMIT,.10,"black")

    # Strap anchors set the measured width. The bottom houses the grip battery,
    # the latch on the bridge and a threaded insert below the lens axis.
    for side,x0,x1 in (("right",LEFT,.89),("left",15.11,RIGHT)):
        for a,b,lo,hi,*_ in body.stepped_profile(.27,step=.07):
            box(parts,side+" strap lug",(x0,10.38+a,10.42+lo),(x1,10.38+b,10.42+hi),"steel_shadow")
    volume(parts,"Card door gasket",15.117,5.29,15.235,9.43,9.44,12.09,"black")
    volume(parts,"Card door",15.230,5.42,15.266,9.33,9.53,12.02,"chassis")
    volume(parts,"USB and release door gasket",.800,5.13,.856,8.97,9.66,11.22,"black")
    volume(parts,"USB and release door",.786,5.21,.812,8.91,9.74,11.14,"chassis")
    for i in range(5):
        volume(parts,"Side port grip",15.264,8.06+i*.13,15.279,8.10+i*.13,10.62,11.15,"edge")
    battery_cover(parts)
    for i in range(7):
        z=9.47+i*.22
        volume(parts,"Tripod foot friction strip",X-1.30,BOTTOM+.008,X+1.30,BOTTOM+.020,z,z+.077,"steel_shadow")
    top_disc(parts,"Tripod insert",X,10.23,BOTTOM,BOTTOM+.019,.36,"mount_steel",bore=.22,face="down")
    top_disc(parts,"Tripod thread bore",X,10.23,BOTTOM+.009,BOTTOM+.020,.215,"black",face="down")
    return parts

XCD_FRONT = FLANGE-13.3
# Half-height and front/rear edge and center coordinates, traced from the
# supplied horizontal cutaway. Adjacent touching elements share a surface.
XCD_GLASS = (
    (287,477,400,507,448,"standard"),
    (195,532,510,548,536,"standard"),
    (208,552,536,574,586,"standard"),
    (169,585,593,618,618,"aspherical"),
    (145,621,648,660,627,"standard"),
    (142,677,669,689,715,"standard"),
    (116,996,973,1012,1010,"standard"),
    (109,1032,1011,1047,1061,"ed"),
    (110,1047,1061,1092,1080,"standard"),
    (123,1093,1082,1106,1100,"ed"),
    (103,1189,1160,1210,1215,"ed"),
    (114,1223,1231,1245,1244,"aspherical"),
    (111,1278,1265,1295,1294,"aspherical"),
    (128,1320,1325,1339,1385,"ed"),
    (209,1438,1421,1453,1453,"ed"),
    (209,1481,1466,1496,1508,"standard"),
)


def xcd_tread(parts,name,z0,z1,radius):
    radial_sides = ("west","east","down","up")
    rows = round((z1-z0)/.40)
    left,top,_,bottom = XCD_KNURL_TILE
    for a,b,lo,hi,sides in voxel_profile.boundary(radius,4.01,mesh.GRID,pixel_sides=True):
        faces = dict.fromkeys(body.FACES)
        for side,x,y in zip(radial_sides,(a,b,(a+b)/2,(a+b)/2),((lo+hi)/2,(lo+hi)/2,lo,hi)):
            if sides[side]:
                column = floor(48*6*atan2(y,x)/(2*pi))%6
                faces[side] = (left+column+.15,top,left+column+.85,bottom)
        if any(faces.values()):
            for i in range(rows):
                start,end = (z0+(z1-z0)*j/rows for j in (i,i+1))
                mesh.box(parts,name,(X+a,Y+lo,start),(X+b,Y+hi,end),"xcd_rubber",faces)
        for side in ("north","south"):
            if sides[side]:
                z = z0 if side == "north" else z1-.012
                box(parts,name+" edge",(X+a,Y+lo,z),(X+b,Y+hi,z+.012),"xcd_rubber",side)


def xcd_top_mark(parts,name,radius,x,z,width,label,material=None):
    span,pixels = body.mosaic_pixels(label)
    cell = width/span
    for column,row,tone in pixels:
        a,b = x-(column-span/2+1)*cell,z+row*cell
        y=Y+mesh.shell_half(radius,a+cell/2-X)
        box(parts,name,(a,y,b),(a+cell,y+.010,b+cell),material or tone,"up")


def lens_parts():
    moving, fixed = [], []
    start = XCD_FRONT
    # 90 mm OD and 86 mm filter. The convex crown sits behind the bayonet lip.
    for a,b,r,bore,material,name in (
            (0,.14,4.50,4.30,"xcd_shoulder","Bayonet front lip"),
            (.14,.72,4.50,4.30,"xcd_metal","Front name collar"),
            (.72,2.61,4.50,3.78,"xcd_metal","Front name collar"),
            (2.61,2.72,4.46,3.79,"xcd_seal","Name collar seam"),
            (2.72,3.49,4.47,3.90,"xcd_shoulder","Front shoulder"),
            (3.49,3.66,4.33,3.90,"xcd_metal","Front shoulder rolled edge"),
            (3.66,8.18,3.97,3.56,"tube","Sliding inner barrel")):
        mesh.extrude(moving,name,start+a,start+b,r,material,bore=bore)
    for i in range(4):
        z = start+.18+i*.113
        mesh.extrude(moving,"Filter thread ridge",z,z+.032,4.34,"xcd_thread",bore=4.26)
    mesh.extrude(moving,"Recessed face lettering ring",start+.55,start+.68,4.28,"xcd_seal",bore=3.77)
    mesh.front_element(moving,start+1.18,3.77,(287,477,400,508,472,"standard"),depth_scale=.61)
    xcd_top_mark(moving,"Orange XCD mark",4.50,X,start+.85,.87,"XCD","orange")
    xcd_top_mark(moving,"Zoom model mark",4.50,X,start+1.31,1.86,"35–100")
    volume(moving,"Shallow hood-index lug",X-.31,Y+4.40,X+.31,Y+4.50,start+.19,start+.46,"xcd_seal")
    volume(moving,"Orange hood index",X-.074,Y+4.493,X+.074,Y+4.50,start+.16,start+.35,"orange")
    # Small H and two barrel-specification mosaics sit on the recessed ring face.
    for dx,dy,w,h,name in ((0,4.03,.30,.13,"H face mark"),(-3.25,-2.35,.64,.10,"Focal-range mark"),
                           (3.13,-2.50,.52,.10,"Filter mark")):
        volume(moving,name,X+dx-w/2,Y+dy-h/2,X+dx+w/2,Y+dy+h/2,start+.538,start+.55,"etch")
    for dx in (-.116,.077):
        volume(moving,"H face stem",X+dx,Y+3.88,X+dx+.048,Y+4.19,start+.539,start+.55,"etch")

    plaque_r = mesh.shell_half(4.50,.22)
    volume(moving,"Left heritage plate",X-plaque_r-.027,Y-.40,X-plaque_r+.045,Y+.40,start+.49,start+2.31,"xcd_seal")
    mesh.side_inscription(moving,"Hasselblad plate mosaic",plaque_r+.031,start+.60,.13,1.57,"HASSELBLAD",color="etch")
    for z in (start+.55,start+2.25):
        for y in (Y-.30,Y+.30):
            volume(moving,"Heritage plate screw",X-plaque_r-.031,y-.034,X-plaque_r-.027,y+.034,z-.04,z+.04,"steel_shadow")

    for a,b,r,bore,name,material in (
            (3.63,3.78,4.29,4.01,"Focus collar lip","xcd_metal"),
            (5.04,5.14,4.29,4.01,"Focus ring seal","xcd_seal"),
            (5.14,5.79,4.29,4.01,"Plain divider band","xcd_metal"),
            (7.70,8.43,4.29,3.75,"Engraved zoom scale","xcd_metal"),
            (8.43,8.50,4.27,3.70,"Zoom scale seal","xcd_seal"),
            (8.50,9.66,4.28,3.66,"Fixed index band","xcd_metal"),
            (10.43,10.84,4.28,3.52,"Control ring heel","xcd_metal"),
            (10.84,11.02,4.21,3.46,"Taper rim","xcd_seal"),
            (11.02,11.45,4.12,3.40,"Outer taper","xcd_metal"),
            (11.45,11.64,4.00,3.31,"Taper chamfer","xcd_shoulder"),
            (11.64,12.24,3.87,3.12,"Tail collar","xcd_metal"),
            (12.24,12.72,3.73,3.06,"Tail bevel","xcd_metal"),
            (12.72,13.17,3.50,2.94,"Bayonet shroud","xcd_seal")):
        mesh.extrude(fixed,name,start+a,start+b,r,material,bore=bore)
    for a,b,name in ((3.78,5.04,"Focus ring"),(5.79,7.70,"Zoom ring"),(9.66,10.43,"Control ring")):
        xcd_tread(fixed,name,start+a,start+b,4.34)
    for value,offset in zip(("35","45","60","75","100"),(0,-1.25,-2.30,-3.17,-3.82)):
        xcd_top_mark(fixed,"Zoom scale "+value,4.29,X+offset,start+8.04,.33 if value!="100" else .46,value)
    y=Y+mesh.shell_half(4.28,0)
    volume(fixed,"Orange zoom witness line",X-.045,y,X+.045,y+.011,start+8.51,start+9.02,"orange")
    mesh.extrude(fixed,"Brushed rear bayonet",FLANGE-.13,FLANGE+.39,3.46,"mount_steel",bore=2.90)
    mesh.extrude(fixed,"Bayonet rear seat",FLANGE+.39,FLANGE+.50,3.31,"steel_shadow",bore=2.83)
    mesh.extrude(fixed,"Recessed rear glass",FLANGE+.05,FLANGE+.20,2.55,"black",end_tile=mesh.REAR_GLASS,front=False)
    for x,y,w,h in ((-2.42,0,.37,3.85),(2.42,0,.37,3.85),(0,1.96,4.50,.49),(0,-1.96,4.50,.49)):
        volume(fixed,"Rectangular rear baffle",X+x-w/2,Y+y-h/2,X+x+w/2,Y+y+h/2,FLANGE+.20,FLANGE+.40,"black")
    mount_contacts(fixed,FLANGE+.42,True)
    return fixed,moving


def write_model(key, parts, *, mounted=False, component=False):
    elements = [{"from":a,"to":b,"faces":mesh.game_faces(name,faces)} for name,a,b,faces in parts]
    transforms = mesh.display(mounted,False)
    model = {
        "gui_light":"front","textures":{"lens":"physical_camera:item/hasselblad_x2d_xcd",
        "particle":"physical_camera:item/hasselblad_x2d_xcd","glass":"physical_camera:item/front_lens_coating"},
        "display":transforms,"elements":elements,
    }
    if not component:
        mesh.fit_item_displays(model,mounted)
        transforms["gui"] = body.fit_display(elements,[22,150,0],14.25)
    body.write_json(body.ASSETS/"models/item"/f"{key}.json",model)
    body.write_json(body.ASSETS/"items"/f"{key}.json",
                    {"model":{"type":"minecraft:model","model":f"physical_camera:item/{key}"}})


def mirror_geometry(parts):
    lateral_faces = {"west":"east","east":"west"}
    return [(name,(16-b[0],a[1],a[2]),(16-a[0],b[1],b[2]),
             {lateral_faces.get(side,side):uv for side,uv in faces.items()})
            for name,a,b,faces in parts]


def wordmark(parts,name,x,y,z,width,side):
    columns,pixels = body.mosaic_pixels("HASSELBLAD")
    cell = width/columns
    for i,j,_ in pixels:
        left = x+(columns-1-i if side == "north" else i)*cell
        bottom = y+(5-j)*cell
        depth = z(bottom+cell*.5) if callable(z) else z
        box(parts,name,(left,bottom,depth-.008),(left+cell,bottom+cell,depth),
            "chassis" if side == "north" else "etch",side)


def plan(key,name,lens):
    projected = diagram.project(diagram.load_model(key))
    scale = diagram.fit_scale(projected)
    mask = diagram.mask(projected,diagram.center_on_canvas(projected,scale,diagram.OUTLINE_GRID),diagram.OUTLINE_GRID)
    result = diagram.outline(diagram.stroke(mask))
    if lens:
        place = diagram.center_on_canvas(projected,scale,diagram.GLASS_GRID)
        glass = Image.new("RGBA",(diagram.GLASS_GRID,diagram.GLASS_GRID))
        draw = ImageDraw.Draw(glass)
        samples = tuple(i/12 for i in range(-12,13))
        scale_x = 13.3/(1566-376)
        scale_r = 4.50/(920-536)
        for radius,fe,fc,re,rc,material in XCD_GLASS:
            def surface(edge,centre,steps):
                return [place(X-16+t*radius*scale_r,
                              -(XCD_FRONT+(centre-376+(edge-centre)*t*t)*scale_x)) for t in steps]
            poly = surface(fe,fc,samples)+surface(re,rc,reversed(samples))
            diagram.draw_glass(draw,poly,diagram.GLASS[material])
        interior = diagram.mask(projected,place,diagram.GLASS_GRID).filter(ImageFilter.MinFilter(7))
        glass.putalpha(ImageChops.multiply(glass.getchannel("A"),interior))
        result = Image.alpha_composite(glass,result)
    result.save(body.ASSETS/"textures/gui"/name)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--editable-dir",type=Path)
    parser.add_argument("--assets-dir",type=Path,
                        default=body.EXPORT_ROOT/"x2d-ii-review"/"assets"/"physical_camera")
    args = parser.parse_args()
    export = args.editable_dir
    original = body.ASSETS
    body.ASSETS = mesh.ASSETS = args.assets_dir
    for directory in ("models/item","items","textures/item","textures/gui"):
        (body.ASSETS/directory).mkdir(parents=True,exist_ok=True)
    for relative in ("models/item/nikon_z8.json","textures/item/nikon_z8.png",
                     "textures/item/nikon_z8_lcd.png","textures/item/front_lens_coating.png"):
        if (original/relative).resolve() != (body.ASSETS/relative).resolve():
            copyfile(original/relative,body.ASSETS/relative)

    with Image.open(original/"textures/item/nikon_z8.png") as z8:
        source = tuple(round(c*z8.width/body.ATLAS_SIZE) for c in body.P["sensor"])
        left,top,right,bottom = SENSOR_TILE
        enlarged = z8.crop(source).convert("RGB").resize((right-left,bottom-top),Image.Resampling.NEAREST)
        mesh.ATLAS.paste(enlarged,(left,top))
    def grip_texture(_u,_v,x,y):
        grain = (x*x+11*y*y+3*x*y)%9-4
        return tuple(value+grain for value in (32,33,35))

    mesh.tile(GRIP_TILE,grip_texture)
    def knurl_texture(_u,_v,x,y):
        # Recessed H marks, each repeated between plain axial gutters.
        groove = y in (2,3,4) and (x in (1,4) or y==3 and 1<x<4)
        value = 22 if groove else 53 if y == 5 and x in (1,4) else 42
        return value,value,value+2
    mesh.tile(XCD_KNURL_TILE,knurl_texture)
    mesh.ATLAS.save(body.ASSETS/"textures/item"/TEXTURE)
    camera = mirror_geometry(body_parts())
    face_mark_width = 5.02
    wordmark(camera,"Front engraving",16-X-face_mark_width/2,11.56,
             lambda y: 8.272+.71*int((y-11.41)*11/1.11)/11,face_mark_width,"north")
    wordmark(camera,"Rear engraving",3.95,3.02,12.997,3.61,"south")
    fixed,moving = lens_parts()
    fixed,moving = mirror_geometry(fixed),mirror_geometry(moving)
    centred = mesh.translated(fixed+moving,(X-8,8-Y,8-FLANGE+6.65))
    write_model(BODY,camera,mounted=True)
    write_model(LENS,centred)
    write_model(FIXED,camera+fixed,mounted=True,component=True)
    write_model(FRONT,moving,mounted=True,component=True)
    write_model(SET,camera+fixed+moving,mounted=True)
    plan(BODY,"x2d_ii_body_plan.png",False)
    plan(SET,"x2d_ii_xcd35_100_plan.png",True)
    render_item(BODY,body.ASSETS/"textures/gui"/"assembly_preview_x2d_ii.png")
    render_item(SET,body.ASSETS/"textures/gui"/"assembly_preview_xcd35_100.png")
    if export:
        export.mkdir(parents=True,exist_ok=True)
        for key,parts in ((BODY,camera),(LENS,centred),(SET,camera+fixed+moving)):
            mesh.editable(key,parts,{},output=export,texture=TEXTURE)
        views = (("front",(0,0,-1),0),("back",(0,0,1),0),("top",(0,1,.001),0),
                 ("bottom",(0,-1,.001),0),("side",(-1,0,0),0),("front-angle",(.39,.33,-1),0))
        for name,view,roll in views:
            render_item(BODY,export/f"x2d-ii-{name}.png",view,size=(920,600),
                        clockwise=roll,background=(90,96,105))
        render_item(SET,export/"x2d-ii-xcd35-100e.png",view=(.28,.52,-1),
                    size=(1100,690),background=(90,96,105))

        compare = Image.new("RGB",(1220,586),(90,96,105))
        labels = ImageDraw.Draw(compare)
        font = ImageFont.truetype("C:/Windows/Fonts/msyh.ttc",25)
        for i,key in enumerate((BODY,"nikon_z8")):
            view = (0,0,-1)
            parts,poses,texture,centre,_ = load_preview(key,1,view=view)
            centre[1] = min(start[1] for _,start,_,_ in parts)+(500-265)/38
            image = body.render(view,610,530,38,(90,96,105),centre,
                                parts=parts,poses=poses,textures=[(0,texture)])
            compare.paste(image,(610*i,56))
            labels.text((610*i+28,17),("X2D II 100C","Nikon Z 8")[i],
                        font=font,fill=(243,245,250))
        compare.save(export/"x2d-ii-z8-same-scale.png")


if __name__ == "__main__":
    main()
