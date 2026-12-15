"""Build item definitions that share a single HD Z8 body across all Z-mount lenses."""

from copy import deepcopy
import json
from pathlib import Path


ASSETS = Path(__file__).resolve().parents[2]/"src/main/resources/assets/physical_camera"
BODY = "nikon_z8_hd"
NORMAL_LENSES = (
    ("nikon_z8_z14_24", 14, 1),
    ("nikon_z8_z24_120_24", 24, 1),
    ("nikon_z8_z24_120_120", 120, 1),
    ("nikon_z8_z58_noct", 58, 1),
    ("nikon_z8_z100_400_100", 100, .72),
    ("nikon_z8_z100_400_400", 400, .72),
)
HD_LENSES = (
    ("nikon_z8_z14_24_hd", 14),
    ("nikon_z8_z24_120_hd", 24),
    ("nikon_z8_z100_400_hd", 100),
    ("nikon_z8_z600_hd", 600),
)
TINT = [{"type": "minecraft:constant", "value": 14018803}]


def read_model(name):
    return json.loads((ASSETS/"models/item"/f"{name}.json").read_text(encoding="utf-8"))


def write(folder, name, data, *, assets=ASSETS):
    (assets/folder/f"{name}.json").write_text(json.dumps(data, separators=(",", ":"))+"\n", encoding="utf-8")


def model(name, tinted=False):
    return {"type": "minecraft:model", "model": f"physical_camera:item/{name}",
            **({"tints": TINT} if tinted else {})}


def item(name, definition, *, assets=ASSETS):
    write("items", name, {"model": definition}, assets=assets)


def fitted_name(original):
    return BODY + original.removeprefix("nikon_z8")


def lens_name(original):
    return "z8_hd_lens_" + original


def lens_only(original, body, scale=1, strip=True):
    data = read_model(original)
    data.pop("parent", None)
    data.setdefault("elements", [])
    if "dream_studio_hd_lens" in data["textures"]:
        data["textures"].setdefault("particle", "#dream_studio_hd_lens")
    if data["elements"] and strip:
        elements = data["elements"]
        for part, old in zip(elements, body["elements"], strict=False):
            for limit in ("from", "to"):
                match = all(abs(x-(8+(y-8)*scale)) < .000002 for x,y in zip(part[limit],old[limit]))
                if not match:
                    raise ValueError(f"{original} does not start with the original Z8 body")
        if len(elements) <= len(body["elements"]):
            raise ValueError(f"{original} has no lens geometry")
        data["elements"] = elements[len(body["elements"]):]
        needed = {face["texture"][1:] for part in data["elements"] for face in part["faces"].values()}
        data["textures"] = {key: value for key,value in data["textures"].items()
                            if key in needed or key == "particle"}
    data["display"] = {**deepcopy(body["display"]), **data.get("display", {})}
    name = lens_name(original)
    write("models/item", name, data)
    return name, data["display"]


def with_portrait(name, definition, suffix, *, prefix="z8_hd_icon", assets=ASSETS):
    icon = prefix+suffix
    write("models/item", icon, {
        "gui_light": "front",
        "textures": {"icon": f"physical_camera:item/{icon}", "particle": "#icon"},
        "elements": [{"from": [0,0,8], "to": [16,16,8],
                      "faces": {"south": {"uv": [0,0,16,16], "texture": "#icon"}}}],
    }, assets=assets)
    item(name, {"type": "minecraft:select", "property": "minecraft:display_context",
                "fallback": definition, "cases": [{"when": "gui", "model": model(icon)}]}, assets=assets)


def assembled(name, lenses, display, suffix, scale=1):
    # The longest voxel lenses store a scaled mesh to stay inside JSON's coordinate range.
    # Both components retain the same final scale, center, and rotation in each draw context.
    body_display = deepcopy(display)
    for pose in body_display.values():
        pose["scale"] = [round(value*scale, 9) for value in pose.get("scale", [1,1,1])]
    body_pose = name+"_body"
    write("models/item", body_pose, {"parent": f"physical_camera:item/{BODY}", "display": body_display})
    with_portrait(name, {"type": "minecraft:composite", "models": [model(body_pose, True), *lenses]}, suffix)


def generate():
    base = read_model("nikon_z8")
    write("models/item", BODY, {
        "gui_light": "front",
        "textures": {
            "dream_studio_hd_lens": "physical_camera:item/z8_hd",
            "dream_studio_hd_glass": "physical_camera:item/z8_hd_glass",
            "dream_studio_hd_mount": "#dream_studio_hd_lens",
            "particle": "#dream_studio_hd_lens",
        },
        "display": base["display"],
        "elements": [],
    })
    with_portrait(BODY, model(BODY, True), "")
    for original, focal, scale in NORMAL_LENSES:
        lens, display = lens_only(original, base, scale)
        assembled(fitted_name(original), [model(lens)], display, f"_{focal}", scale)
    lens, display = lens_only("nikon_z8_z600_barrel", base, .51)
    for focal in (600, 840):
        switch = f"z600_switch_{focal}"
        assembled(fitted_name(f"nikon_z8_z600_{focal}"), [model(lens), model(switch)], display, f"_{focal}", .51)
    for original, focal in (*HD_LENSES, ("nikon_z8_z600_hd_tc", 600)):
        lens, display = lens_only(original, base)
        assembled(fitted_name(original), [model(lens, True)], display, f"_{focal}_lens_hd")
    for original, scale, strip, hd in (
            ("z8_zoom_body", 1, True, False), ("z8_100_400_fixed", .72, True, False),
            ("z8_100_400_front", .72, False, False), ("z8_z24_hd_fixed", 1, False, True),
            ("z8_z100_hd_fixed", 1, False, True)):
        lens, _ = lens_only(original, base, scale, strip)
        item(lens, model(lens, hd))


if __name__ == "__main__":
    generate()
