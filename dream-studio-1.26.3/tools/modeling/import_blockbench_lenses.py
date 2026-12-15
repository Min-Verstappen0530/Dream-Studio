"""Import the seven Z-mount Blockbench models without changing the calibrated item poses."""

import argparse
import base64
from copy import deepcopy
from dataclasses import dataclass
import json
from pathlib import Path

from make_hd_z8_items import ASSETS, generate as generate_hd_body, read_model, write, with_portrait


@dataclass(frozen=True)
class Variant:
    source: str
    standalone: str
    mounted: str
    focal: int
    scale: float = 1
    standalone_axis_y: float = 8


VARIANTS = (
    Variant("nikon-z14-24", "nikkor_z_14_24", "nikon_z8_z14_24", 14),
    Variant("nikon-z24-120-24mm", "nikon_z24_120_24", "nikon_z8_z24_120_24", 24),
    Variant("nikon-z24-120-120mm", "nikon_z24_120_120", "nikon_z8_z24_120_120", 120),
    Variant("nikon-z100-400-100mm", "nikon_z100_400_100", "nikon_z8_z100_400_100", 100, .72, 8.72),
    Variant("nikon-z100-400-400mm", "nikon_z100_400_400", "nikon_z8_z100_400_400", 400, .72, 8.72),
    Variant("nikon-z600-tc-600mm", "nikkor_z_600_tc", "nikon_z8_z600_600", 600, .51, 8.255),
    Variant("nikon-z600-tc-840mm", "nikon_z600_tc_840", "nikon_z8_z600_840", 840, .51, 8.255),
)
# These front-head parts move with the inner extension even where they are
# grouped under Fixed Barrel in the editable project.
FRONT_HEAD = ("Front head", "Hood bayonet", "Hood lug", "Front legend", "Front protective",
              "Front filter", "Recessed filter", "Front glass", "Front optical baffle", "Hood alignment")


def cube(element, textures):
    if element["type"] != "cube" or element.get("box_uv"):
        raise ValueError(f"Expected a face-mapped cube, found {element['name']}")
    result = {key: element[key] for key in ("from", "to")}
    angles = [(axis, value) for axis,value in zip("xyz", element.get("rotation", ())) if value]
    if len(angles) > 1:
        raise ValueError(f"Item cuboid {element['name']} rotates around multiple axes")
    if angles:
        axis, angle = angles[0]
        result["rotation"] = {"origin": element["origin"], "axis": axis, "angle": angle}
    faces = {}
    for side, face in element["faces"].items():
        index = face.get("texture")
        if index is None:
            continue
        texture = textures[index]
        uv_size = [texture.get("uv_width", texture["width"]), texture.get("uv_height", texture["height"])]
        faces[side] = {**face, "texture": "#glass" if index == 1 else "#lens",
                       "uv": [round(value*16/uv_size[i%2],6) for i,value in enumerate(face["uv"])]}
    result["faces"] = faces
    return result


def translate(element, offset):
    def shifted(point):
        return [round(value + delta, 6) for value,delta in zip(point, offset)]

    result = {**element, "from": shifted(element["from"]), "to": shifted(element["to"])}
    if "rotation" in element:
        result["rotation"] = {**element["rotation"], "origin": shifted(element["rotation"]["origin"])}
    return result


def load(directory, variant, embedded):
    source = json.loads((directory/f"{variant.source}.bbmodel").read_bytes())
    if source["meta"]["model_format"] != "java_block":
        raise ValueError(f"{variant.source} must be a Java Block/Item model")
    textures = source["textures"]
    if len(textures) != 2:
        raise ValueError(f"{variant.source} is missing its barrel or glass atlas")
    for texture in textures:
        path = Path(texture["name"])
        if path.name != texture["name"] or path.suffix != ".png":
            raise ValueError(f"Invalid embedded texture name: {texture['name']}")
        data = base64.b64decode(texture["source"].removeprefix("data:image/png;base64,"), validate=True)
        if embedded.setdefault(path.name, data) != data:
            raise ValueError(f"Conflicting embedded atlas: {texture['name']}")
    elements = source["elements"]
    flange = {element["from"][2] for element in elements if element["name"] == "Rear silver bayonet"}
    seat, = flange
    x,y,z = (8+(value-8)*variant.scale for value in (6.47,6.69,5.54))
    shift = (x-8, y-variant.standalone_axis_y, z-seat)
    standalone = [cube(element,textures) for element in elements]
    mounted = [translate(element,shift) for element in standalone]
    return [element["name"] for element in elements], standalone, mounted


def replace(name, elements, prefix=()):
    model = read_model(name)
    if prefix and "atlas" not in model["textures"]:
        model["textures"]["atlas"] = model["textures"].pop("body")
    model["elements"] = [*prefix,*elements]
    if any(not -16.000001 <= value <= 32.000001 for e in model["elements"]
           for boundary in ("from","to") for value in e[boundary]):
        raise ValueError(f"{name} exceeds Java item cube bounds")
    if any(face["texture"][1:] not in model["textures"] for e in model["elements"] for face in e["faces"].values()):
        raise ValueError(f"{name} references an undefined atlas")
    write("models/item", name, model)


def mounted_body(body, scale):
    elements = deepcopy(body)
    for element in elements:
        for key in ("from","to"):
            element[key] = [round(8+(v-8)*scale,6) for v in element[key]]
        if "rotation" in element:
            rotation = element["rotation"]
            rotation["origin"] = [round(8+(v-8)*scale,6) for v in rotation["origin"]]
    return elements


def import_models(directory):
    textures = {}
    variants = {variant.focal: load(directory,variant,textures) for variant in VARIANTS}
    body = read_model("nikon_z8")["elements"]
    for variant in VARIANTS:
        _, standalone, mounted = variants[variant.focal]
        if variant.focal != 840:
            replace(variant.standalone,standalone)
        if variant.focal < 600:
            replace(variant.mounted,mounted,mounted_body(body,variant.scale) if variant.scale != 1 else body)

    short_names, _, short = variants[24]
    long_names, _, extended = variants[120]
    fixed, front = [], []
    for name, element in zip(short_names,short,strict=True):
        (front if name.startswith(FRONT_HEAD) else fixed).append(element)
    # The extended sleeve tails are hidden when retracted and exposed gradually by Z8ZoomModel.
    front.extend(translate(element,(0,0,4.9)) for name,element in zip(long_names,extended)
                 if name == "Inner extension barrel")
    outer = [translate(element,(0,0,3.15)) for name,element in zip(long_names,extended)
             if name.startswith("Outer extension")]
    replace("z8_zoom_body",fixed,body)
    replace("z8_zoom_front",front)
    replace("z8_zoom_outer",outer)

    fixed, front = [], []
    for short, long in zip(variants[100][2],variants[400][2],strict=True):
        if short == long:
            fixed.append(short)
        elif translate(short,(0,0,-4.9*.72)) == long:
            front.append(short)
        else:
            raise ValueError("100–400 endpoints contain a non-telescoping change")
    replace("z8_100_400_fixed",fixed,mounted_body(body,.72))
    replace("z8_100_400_front",front)

    without_tc, with_tc = variants[600][2], variants[840][2]
    common = next(i for i,(left,right) in enumerate(zip(without_tc,with_tc,strict=True)) if left != right)
    replace("nikon_z8_z600_barrel",without_tc[:common],mounted_body(body,.51))
    replace("z600_switch_600",without_tc[common:])
    replace("z600_switch_840",with_tc[common:])
    for name, data in textures.items():
        (ASSETS/"textures/item"/name).write_bytes(data)

    for variant in VARIANTS:
        for name in (variant.standalone,variant.mounted):
            path = ASSETS/"items"/f"{name}.json"
            if not path.exists():
                continue
            definition = json.loads(path.read_bytes())["model"]
            if definition["type"] == "minecraft:select":
                definition = definition["fallback"]
            with_portrait(name,definition, name, prefix="lens_icon_")
    for alias,target in (("nikkor_z_24_120","nikon_z24_120_24"),("nikkor_z_100_400","nikon_z100_400_100")):
        path = ASSETS/"items"/f"{target}.json"
        (ASSETS/"items"/f"{alias}.json").write_bytes(path.read_bytes())
    generate_hd_body()


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directory",type=Path,help="directory containing the seven .bbmodel files")
    import_models(parser.parse_args().directory)
