"""Keep loose and mounted equipment at the same scale in dropped item renders."""

import argparse
from itertools import product
import json
from math import cos, radians, sin
from pathlib import Path
import re


GROUND_SCALE = .4004
GROUND_BASE = .094
LONG_ZOOM_GEOMETRY_SCALE = .72
SUPERTELE_GEOMETRY_SCALE = .51
COMPONENTS = {
    "z8_zoom_body": "nikon_z8_z24_120_24",
    "z8_zoom_outer": "nikon_z8_z24_120_24",
    "z8_zoom_front": "nikon_z8_z24_120_24",
    "z8_100_400_fixed": "nikon_z8_z100_400_100",
    "z8_100_400_front": "nikon_z8_z100_400_100",
    "z600_switch_600": "nikon_z8_z600_barrel",
    "z600_switch_840": "nikon_z8_z600_barrel",
    "x2d_ii_xcd_fixed": "hasselblad_x2d_ii_xcd35_100",
    "x2d_ii_xcd_front": "hasselblad_x2d_ii_xcd35_100",
}


def geometry_scale(name):
    if name.startswith(("nikon_z100_400_", "nikon_z8_z100_400_")):
        return LONG_ZOOM_GEOMETRY_SCALE
    if name.startswith(("nikkor_z_600_", "nikon_z8_z600_")):
        return SUPERTELE_GEOMETRY_SCALE
    return 1


def ground_transform(name, elements):
    low = [float("inf")]*3
    high = [float("-inf")]*3
    for element in elements:
        rotation = element.get("rotation")
        points = product(*zip(element["from"],element["to"]))
        if rotation and rotation["angle"]:
            axis = "xyz".index(rotation["axis"])
            u, v = (axis+1)%3, (axis+2)%3
            angle = radians(rotation["angle"])
            c, s = cos(angle), sin(angle)
            scale = 1/abs(c) if rotation.get("rescale") else 1
            origin = rotation["origin"]
            rotated = []
            for point in points:
                point = list(point)
                a, b = point[u]-origin[u], point[v]-origin[v]
                point[u] = origin[u] + scale*(c*a-s*b)
                point[v] = origin[v] + scale*(s*a+c*b)
                rotated.append(point)
            points = rotated
        for point in points:
            for axis, value in enumerate(point):
                low[axis] = min(low[axis],value)
                high[axis] = max(high[axis],value)
    scale = GROUND_SCALE/geometry_scale(name)
    x, _, z = ((lo+hi)/2 for lo,hi in zip(low,high))
    translation = ((8-x)*scale, GROUND_BASE+(8-low[1])*scale, (8-z)*scale)
    return {"translation": [round(value,8) for value in translation], "scale": [round(scale,8)]*3}


def update_models(folder):
    sources = {path.stem: path.read_text(encoding="utf-8") for path in folder.glob("*.json")}
    transforms = {}
    for name, source in sources.items():
        model = json.loads(source)
        if model.get("elements") and name not in COMPONENTS:
            transforms[name] = ground_transform(name,model["elements"])
    for name, parent in COMPONENTS.items():
        transforms[name] = transforms[parent]

    for name, transform in transforms.items():
        source = sources[name]
        if json.loads(source)["display"]["ground"] == transform:
            continue
        updated, count = re.subn(r'("ground"\s*:\s*)\{[^{}]*\}',
                                 lambda match: match[1]+json.dumps(transform,separators=(",",":")),
                                 source)
        if count != 1:
            raise ValueError(f"Expected a ground transform in {name}")
        (folder/f"{name}.json").write_text(updated,encoding="utf-8")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("models", type=Path, nargs="+", help="Item-model directories to update")
    for models in parser.parse_args().models:
        update_models(models)
