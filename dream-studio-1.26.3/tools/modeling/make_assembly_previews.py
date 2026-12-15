"""Render assembly models at a common scale and resolution from the item assets."""

from itertools import product
import json

import numpy as np
from PIL import Image
import make_z8 as body
from make_z100_400 import SCALE as LONG_MODEL_SCALE
from make_z600_tc import SCALE as SUPERTELE_MODEL_SCALE


WIDTH, HEIGHT = 640, 352
VIEW = np.array((-.68,.45,-1))
VIEW /= np.linalg.norm(VIEW)
BACKGROUND = (249,7,241)


def load(name, scale, *, view=VIEW):
    assets = body.ASSETS
    model = json.loads((assets/"models/item"/f"{name}.json").read_text(encoding="utf-8"))
    images = {key: Image.open(assets/"textures"/(path.split(":")[1]+".png")).convert("RGBA")
              for key,path in model["textures"].items()}
    atlas = Image.new("RGBA",(sum(image.width for image in images.values()),max(i.height for i in images.values())))
    tiles = {}
    cursor = 0
    for key,image in images.items():
        atlas.paste(image,(cursor,0))
        tiles[key] = (cursor, image.width/16, image.height/16)
        cursor += image.width
    parts, poses, corners = [], {}, []

    def coordinates(values):
        return [(v-8)/scale+8 for v in values]

    for i, element in enumerate(model["elements"]):
        a,b = coordinates(element["from"]),coordinates(element["to"])
        faces = {}
        for side, face in element["faces"].items():
            u,v,U,V = face["uv"]
            x,s,t = tiles[face["texture"].removeprefix("#")]
            faces[side] = (x+u*s,v*t,x+U*s,V*t)
        parts.append(("",a,b,faces))
        if "rotation" in element:
            poses[i] = {**element["rotation"],"origin":coordinates(element["rotation"]["origin"])}
        # A padded fit from the cuboid extents leaves room for the small rotations.
        bounds = np.asarray(list(product(*zip(a,b))))
        if i in poses:
            origin = np.asarray(poses[i]["origin"])
            angle = np.deg2rad(poses[i]["angle"])
            c,s = np.cos(angle),np.sin(angle)
            matrix = {"x": ((1,0,0),(0,c,s),(0,-s,c)),
                      "y": ((c,0,-s),(0,1,0),(s,0,c)),
                      "z": ((c,s,0),(-s,c,0),(0,0,1))}[poses[i]["axis"]]
            bounds = (bounds-origin) @ np.asarray(matrix)+origin
        corners.extend(bounds)
    forward = np.asarray(view,dtype=float)
    forward = forward/np.linalg.norm(forward)
    right = np.cross((0,1,0),forward)
    right /= np.linalg.norm(right)
    up = np.cross(forward,right)
    basis = np.stack((right,up,forward),axis=1)
    extents = np.asarray(corners) @ basis
    low, high = extents.min(axis=0), extents.max(axis=0)
    centre = (low+high)/2 @ basis.T
    return parts, poses, atlas, centre, high-low


def fit_to_canvas(image, width, height, padding):
    cropped = image.crop(image.getchannel("A").getbbox())
    # Use the available width or height without stretching the silhouette.
    scale = min((width-2*padding)/cropped.width, (height-2*padding)/cropped.height)
    size = (round(cropped.width*scale), round(cropped.height*scale))
    cropped = cropped.resize(size, Image.Resampling.NEAREST)
    canvas = Image.new("RGBA", (width,height))
    canvas.paste(cropped, ((width-cropped.width)//2, (height-cropped.height)//2))
    return canvas


def write_previews():
    sources = (
        ("body","nikon_z8",1),
        ("24_120","nikon_z8_z24_120_24",1),
        ("100_400","nikon_z8_z100_400_100",LONG_MODEL_SCALE),
        ("58_noct","nikon_z8_z58_noct",1),
        ("600","nikon_z8_z600_barrel",SUPERTELE_MODEL_SCALE),
        ("14_24","nikon_z8_z14_24",1),
        ("x2d_ii","hasselblad_x2d_ii",1),
        ("xcd35_100","hasselblad_x2d_ii_xcd35_100",1),
    )
    folder = body.ASSETS/"textures/gui"
    for suffix,name,scale in sources:
        parts,poses,atlas,centre,extent = load(name,scale)
        fit = min((WIDTH-32)/extent[0],(HEIGHT-32)/extent[1])
        preview = body.render(VIEW,WIDTH,HEIGHT,fit,BACKGROUND,centre,
                              parts=parts,poses=poses,textures=[(0,atlas)])
        pixels = np.array(preview)
        alpha = np.where(np.all(pixels==BACKGROUND,axis=2),0,255).astype(np.uint8)
        preview.putalpha(Image.fromarray(alpha))
        fit_to_canvas(preview,WIDTH,HEIGHT,16).save(folder/f"assembly_preview_{suffix}.png")

    for path in sorted(folder.glob("*_plan.png")):
        with Image.open(path) as image:
            plan = fit_to_canvas(image.convert("RGBA"),448,448,16)
        plan.save(path)


def main():
    write_previews()
    parts,poses,atlas,centre,extent = load("nikon_z8_z58_noct",1)
    icon_size = 128
    render_size = icon_size * 3
    icon = body.render(VIEW, render_size, render_size, (render_size - 24) / max(extent[:2]),
                       BACKGROUND, centre, parts=parts, poses=poses, textures=[(0, atlas)])
    pixels = np.asarray(icon)
    alpha = np.where(np.all(pixels == BACKGROUND, axis=2), 0, 255).astype(np.uint8)
    icon.putalpha(Image.fromarray(alpha))
    icon.resize((icon_size, icon_size), Image.Resampling.LANCZOS).save(body.ASSETS / "icon.png")


if __name__ == "__main__":
    main()
