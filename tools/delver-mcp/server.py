"""MCP server for making Delver HD: talks to the running game through the Delver HD dev tools.

The game half (mods/HDDelver/src/hddelver/DevTools.java) only runs when hddelver-dev-tools.txt
exists in the Delver folder (beside delver.jar), and only listens on this computer (127.0.0.1:47811). This script speaks
MCP over stdin/stdout and needs nothing beyond Python's own library.

Set DELVER_DIR if Delver is not in Steam's usual folder.
"""
import base64
import json
import os
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

GAME = os.environ.get("DELVER_DIR", r"C:\Program Files (x86)\Steam\steamapps\common\Delver")
SHADERS = os.path.join(GAME, "mods", "HDDelver", "shaders")
BASE = "http://127.0.0.1:47811"
SHADER_FILES = ["post_filter_hd.frag", "main.frag", "main-transparent.frag", "sprite.frag", "water.frag", "water-edges.frag"]

PLACE = {
    "x": {"type": "number", "description": "Where to stand, across, in tiles"},
    "y": {"type": "number", "description": "Where to stand, along, in tiles"},
    "z": {"type": "number", "description": "The player's height (if left out, kept as high above the floor as now)"},
    "lx": {"type": "number", "description": "Look at this point: across"},
    "ly": {"type": "number", "description": "Look at this point: along"},
    "lh": {"type": "number", "description": "Look at this point: height (eye height if left out)"},
    "rot": {"type": "number", "description": "Turn, as the game keeps it (radians); instead of lx/ly"},
    "yrot": {"type": "number", "description": "Tilt up/down, as the game keeps it (radians)"},
}
PICTURE = {
    "debug": {"type": "string", "enum": ["none", "ao", "shadow", "haze", "wet", "bounce", "mist", "dust", "focus"],
              "description": "Show one part of the HD filter alone"},
    "scale": {"type": "number", "description": "Picture size as a part of the screen, 0.1 to 1 (default 0.5)"},
    "frames": {"type": "integer", "description": "Frames to wait before the picture (default 4 if moved, else 2)"},
}

TOOLS = [
    {"name": "status", "description": "Is the game reachable; level, player place and turn, eye, frame rate, debug view.",
     "inputSchema": {"type": "object", "properties": {}}},
    {"name": "screenshot", "description": "A picture of the running game, optionally after moving the view there first "
                                          "and/or showing one part of the HD filter alone (debug).",
     "inputSchema": {"type": "object", "properties": {**PLACE, **PICTURE}}},
    {"name": "look", "description": "Move the player/view and hold it there a few frames (no picture). Returns status.",
     "inputSchema": {"type": "object", "properties": PLACE}},
    {"name": "walk", "description": "Pictures at evenly spaced steps from one place to another, looking at a fixed point: "
                                    "for things that should stay put as you walk (shadows, reflections).",
     "inputSchema": {"type": "object", "properties": {
         "x0": {"type": "number"}, "y0": {"type": "number"}, "x1": {"type": "number"}, "y1": {"type": "number"},
         "steps": {"type": "integer", "description": "How many pictures (default 4)"},
         "z": PLACE["z"], "lx": PLACE["lx"], "ly": PLACE["ly"], "lh": PLACE["lh"], **PICTURE},
         "required": ["x0", "y0", "x1", "y1"]}},
    {"name": "sweep", "description": "Pictures of the same view with a shader constant at each of several values; "
                                     "the constant is put back afterwards.",
     "inputSchema": {"type": "object", "properties": {
         "name": {"type": "string", "description": "Constant, e.g. c_thick"},
         "values": {"type": "array", "items": {"type": "number"}}, **PLACE, **PICTURE},
         "required": ["name", "values"]}},
    {"name": "entities", "description": "Things near the player: class, place, how drawn (sprite sheet/picture or mesh).",
     "inputSchema": {"type": "object", "properties": {"radius": {"type": "number", "description": "Tiles (default 5)"}}}},
    {"name": "figures", "description": "What the HD filter was last given: the figures that cast shaped shadows "
                                       "(with how far each is faded out) and the torches it shades with.",
     "inputSchema": {"type": "object", "properties": {}}},
    {"name": "get_constants", "description": "The tunable constants (const float c_*) in the installed Delver HD shaders.",
     "inputSchema": {"type": "object", "properties": {"filter": {"type": "string", "description": "Only names containing this"}}}},
    {"name": "set_constant", "description": "Set a constant in the installed shaders; the game reloads them at once. "
                                            "This changes the installed copy only (not the repo, not hd-settings.txt).",
     "inputSchema": {"type": "object", "properties": {"name": {"type": "string"}, "value": {"type": "number"}},
                     "required": ["name", "value"]}},
    {"name": "debug_view", "description": "Leave one part of the HD filter shown alone (or 'none' for the normal picture).",
     "inputSchema": {"type": "object", "properties": {"view": PICTURE["debug"]}, "required": ["view"]}},
    {"name": "continue_game", "description": "From the title screen, load a save slot as the title screen does (default: the most recently saved). Refused while a game is being played.",
     "inputSchema": {"type": "object", "properties": {"slot": {"type": "integer", "description": "0, 1 or 2"}}}},
    {"name": "save_check", "description": "From the menu-drawing step (where quitting to the title saves), count this mod's "
                                         "models still in the level's things (should be 0), and optionally save the game there.",
     "inputSchema": {"type": "object", "properties": {"save": {"type": "boolean", "description": "Also save the game (default false)"}}}},
    {"name": "resume", "description": "Close the pause menu (or whatever menu is over the game).",
     "inputSchema": {"type": "object", "properties": {}}},
    {"name": "log", "description": "The game's recent messages (Delver HD lines, shader errors); the mod loader's log if the game is not reachable.",
     "inputSchema": {"type": "object", "properties": {
         "lines": {"type": "integer", "description": "How many (default 40)"},
         "contains": {"type": "string", "description": "Only lines containing this"}}}},
]


def ask(path, params=None, timeout=40):
    query = urllib.parse.urlencode({k: v for k, v in (params or {}).items() if v is not None})
    url = BASE + path + ("?" + query if query else "")
    try:
        with urllib.request.urlopen(url, timeout=timeout) as answer:
            return answer.headers.get("Content-Type", ""), answer.read()
    except urllib.error.HTTPError as problem:
        raise RuntimeError(problem.read().decode("utf-8", "replace"))
    except (urllib.error.URLError, ConnectionError, TimeoutError) as problem:
        raise RuntimeError("The game is not reachable (%s). Is Delver running with Delver HD, and does "
                           "hddelver-dev-tools.txt exist in the Delver folder? Restart Delver after creating it." % problem)


def place_params(args):
    out = {k: args.get(k) for k in PLACE if args.get(k) is not None}
    for k in ("scale", "frames"):
        if args.get(k) is not None:
            out[k] = args[k]
    if args.get("debug"):
        out["debug"] = args["debug"]
    return out


def text(value):
    return {"type": "text", "text": value if isinstance(value, str) else json.dumps(value, indent=1)}


def image(png):
    return {"type": "image", "data": base64.b64encode(png).decode("ascii"), "mimeType": "image/png"}


def shot(params):
    kind, body = ask("/shot", params)
    if not kind.startswith("image/"):
        raise RuntimeError(body.decode("utf-8", "replace"))
    return body


def constants():
    found = {}
    for name in SHADER_FILES:
        path = os.path.join(SHADERS, name)
        if not os.path.exists(path):
            continue
        with open(path, encoding="utf-8", newline="") as f:
            for m in re.finditer(r"const float (c_\w+) = ([-0-9.]+);", f.read()):
                found.setdefault(m.group(1), {"value": float(m.group(2)), "files": []})["files"].append(name)
    return found


def set_constant(name, value):
    if not re.fullmatch(r"c_\w+", name):
        raise RuntimeError("Constants are named c_something")
    changed = []
    for file in SHADER_FILES:
        path = os.path.join(SHADERS, file)
        if not os.path.exists(path):
            continue
        with open(path, encoding="utf-8", newline="") as f:
            source = f.read()
        updated, n = re.subn(r"(const float %s = )[-0-9.]+;" % re.escape(name), r"\g<1>%s;" % repr(float(value)), source)
        if n:
            with open(path, "w", encoding="utf-8", newline="") as f:
                f.write(updated)
            changed.append(file)
    if not changed:
        raise RuntimeError("No installed shader has %s" % name)
    return changed


def call(name, args):
    if name == "status":
        return [text(json.loads(ask("/status")[1]))]
    if name == "screenshot":
        return [image(shot(place_params(args)))]
    if name == "look":
        return [text(json.loads(ask("/look", place_params(args))[1]))]
    if name == "walk":
        steps = max(2, int(args.get("steps", 4)))
        out = []
        for i in range(steps):
            t = i / (steps - 1)
            p = place_params(args)
            p["x"] = args["x0"] + (args["x1"] - args["x0"]) * t
            p["y"] = args["y0"] + (args["y1"] - args["y0"]) * t
            if "lx" not in p:
                raise RuntimeError("walk needs lx and ly, the point to keep looking at")
            out.append(text("step %d: x=%.2f y=%.2f" % (i + 1, p["x"], p["y"])))
            out.append(image(shot(p)))
        return out
    if name == "sweep":
        was = constants().get(args["name"])
        if was is None:
            raise RuntimeError("No installed shader has %s" % args["name"])
        out = []
        try:
            for v in args["values"]:
                set_constant(args["name"], v)
                time.sleep(1.2)   # the game looks for changed shaders about once a second
                p = place_params(args)
                p.setdefault("frames", 6)
                out.append(text("%s = %s" % (args["name"], v)))
                out.append(image(shot(p)))
        finally:
            set_constant(args["name"], was["value"])
        return out
    if name == "entities":
        return [text(json.loads(ask("/entities", {"radius": args.get("radius", 5)})[1]))]
    if name == "figures":
        return [text(json.loads(ask("/figures")[1]))]
    if name == "get_constants":
        c = constants()
        f = args.get("filter")
        return [text({k: v for k, v in sorted(c.items()) if not f or f in k})]
    if name == "set_constant":
        return [text({"set": args["name"], "value": args["value"], "files": set_constant(args["name"], args["value"])})]
    if name == "continue_game":
        return [text(json.loads(ask("/continue", {"slot": args.get("slot")})[1]))]
    if name == "save_check":
        return [text(json.loads(ask("/menusave", {"save": "1" if args.get("save") else None})[1]))]
    if name == "resume":
        return [text(json.loads(ask("/resume")[1]))]
    if name == "debug_view":
        return [text(json.loads(ask("/debug", {"view": args["view"]})[1]))]
    if name == "log":
        try:
            lines = ask("/log")[1].decode("utf-8", "replace").splitlines()
        except RuntimeError:
            # The game is not reachable (or predates /log): the mod loader's own file instead.
            with open(os.path.join(GAME, "modloader-log.txt"), encoding="utf-8", errors="replace") as f:
                lines = f.read().splitlines()
        if args.get("contains"):
            lines = [l for l in lines if args["contains"] in l]
        return [text("\n".join(lines[-int(args.get("lines", 40)):]))]
    raise RuntimeError("Unknown tool " + name)


def reply(id_, result=None, error=None):
    message = {"jsonrpc": "2.0", "id": id_}
    if error is not None:
        message["error"] = error
    else:
        message["result"] = result
    sys.stdout.write(json.dumps(message) + "\n")
    sys.stdout.flush()


def main():
    for line in sys.stdin:
        line = line.strip()
        if not line:
            continue
        try:
            message = json.loads(line)
        except ValueError:
            continue
        method, id_ = message.get("method"), message.get("id")
        if id_ is None:
            continue   # a notification
        if method == "initialize":
            version = message.get("params", {}).get("protocolVersion", "2024-11-05")
            reply(id_, {"protocolVersion": version, "capabilities": {"tools": {}},
                        "serverInfo": {"name": "delver-dev", "version": "1.0"}})
        elif method == "tools/list":
            reply(id_, {"tools": TOOLS})
        elif method == "tools/call":
            params = message.get("params", {})
            try:
                reply(id_, {"content": call(params.get("name"), params.get("arguments") or {})})
            except Exception as problem:
                reply(id_, {"content": [text(str(problem))], "isError": True})
        elif method == "ping":
            reply(id_, {})
        else:
            reply(id_, error={"code": -32601, "message": "Unknown method " + str(method)})


if __name__ == "__main__":
    main()
