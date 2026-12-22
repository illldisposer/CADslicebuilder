bl_info = {
    "name": "Cadi für CADslicebuilder",
    "author": "Christian Krimmel",
    "version": (1, 0, 0),
    "blender": (4, 2, 0),
    "location": "Einstellungen > Add-ons, oder 3D-Ansicht > Seitenleiste (N) > Cadi",
    "description": "Verbindet Blender mit der App CADslicebuilder auf demselben Gerät",
    "category": "Import-Export",
}

import ast
import base64
import builtins
import hmac
import json
import math
import os
import queue
import random
import secrets
import struct
import threading
import time
import traceback
import types
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

import bmesh
import bpy
import mathutils

# Nur auf diesem Gerät erreichbar, und Aufträge nur mit dem Zugangscode.
HOST, PORT = "127.0.0.1", 8765
TICK = 0.2
MAX_BODY = 120 * 1024 * 1024
MAX_TRIANGLES = 1_500_000
MAX_SECONDS = 90
MAX_WRONG_CODES = 10

_jobs = queue.Queue()
_results = {}
_lock = threading.Lock()
_server = None
_beat = time.monotonic()
_status = "gestoppt"
_done = 0
_wrong = 0
_code = ""


class ScriptError(Exception):
    """Fehler, den Cadi im Skript selbst beheben kann."""


class UserHint(Exception):
    """Hinweis, den nur der Nutzer beheben kann."""


# ---------------------------------------------------------------- Zugangscode

def _code_file():
    return os.path.join(bpy.utils.user_resource("CONFIG", create=True), "cadi_code.txt")


def _load_code():
    global _code
    try:
        with open(_code_file(), encoding="ascii") as f:
            _code = f.read().strip()
    except OSError:
        _code = ""
    if len(_code) != 8 or not _code.isdigit():
        _new_code()


def _new_code():
    global _code, _wrong
    _code = "".join(str(secrets.randbelow(10)) for _ in range(8))
    _wrong = 0
    try:
        with open(_code_file(), "w", encoding="ascii") as f:
            f.write(_code)
    except OSError as error:
        print("Cadi: Zugangscode nicht gespeichert:", error)


# ---------------------------------------------------------------- Skriptsperre

ALLOWED_IMPORTS = {"bpy", "bmesh", "math", "random", "mathutils", "mathutils.geometry", "mathutils.noise",
                   "mathutils.bvhtree", "mathutils.kdtree"}
ALLOWED_OPS = {"mesh", "object", "curve", "font", "surface", "transform", "mball"}
# Schreiben, Laden, Programmcode in Blender-Daten, Einstellungen und alles außerhalb der Arbeitsszene.
BLOCKED_ATTRIBUTES = {
    "load", "save", "save_render", "save_as", "write", "libraries", "texts", "as_module", "as_string", "blend_data",
    "preferences", "window_manager", "windows", "window", "screen", "workspace", "app", "utils", "msgbus", "handlers",
    "driver_add", "drivers", "driver", "expression", "script", "filepath", "filepath_raw", "directory", "user_preferences",
    "format_map", "mro", "with_traceback", "asset_mark", "library", "override_library", "temp_override", "scenes",
}
BUILTINS = {n: getattr(builtins, n) for n in (
    "abs all any bool bytes callable chr complex dict divmod enumerate filter float format frozenset hash hex int isinstance "
    "issubclass iter len list map max min next object oct ord pow print range repr reversed round set slice sorted str sum tuple "
    "zip True False None ArithmeticError AssertionError AttributeError Exception IndexError KeyError LookupError NameError "
    "OverflowError RuntimeError StopIteration TypeError ValueError ZeroDivisionError"
).split() if hasattr(builtins, n)}


def _check_script(code):
    """Weist Skripte ab, die mehr wollen als Formen bauen."""
    if len(code) > 60_000:
        raise ScriptError("Das Skript ist zu lang")
    try:
        tree = ast.parse(code)
    except SyntaxError as error:
        raise ScriptError(f"Syntaxfehler in Zeile {error.lineno}: {error.msg}")

    def name_ok(name, node):
        if name.startswith("_") and name != "_":
            raise ScriptError(f"Zeile {node.lineno}: Namen mit führendem Unterstrich ({name}) sind gesperrt")

    def attribute_ok(name, node):
        name_ok(name, node)
        if name in BLOCKED_ATTRIBUTES or name.startswith(("gi_", "f_", "cr_", "ag_", "tb_", "co_")):
            raise ScriptError(f"Zeile {node.lineno}: „.{name}“ ist gesperrt")

    for node in ast.walk(tree):
        if isinstance(node, ast.Import):
            for a in node.names:
                if a.name not in ALLOWED_IMPORTS:
                    raise ScriptError(f"Zeile {node.lineno}: import {a.name} ist gesperrt, erlaubt sind bpy, bmesh, math, random, mathutils")
                if a.asname:
                    name_ok(a.asname, node)
        elif isinstance(node, ast.ImportFrom):
            if node.level or node.module not in ALLOWED_IMPORTS:
                raise ScriptError(f"Zeile {node.lineno}: from {node.module} import … ist gesperrt")
            for a in node.names:
                if a.name == "*":
                    raise ScriptError(f"Zeile {node.lineno}: import * ist gesperrt")
                attribute_ok(a.name, node)
        elif isinstance(node, ast.Attribute):
            attribute_ok(node.attr, node)
        elif isinstance(node, ast.Name):
            name_ok(node.id, node)
        elif isinstance(node, ast.MatchClass):
            for k in node.kwd_attrs:
                attribute_ok(k, node)
        elif isinstance(node, (ast.ClassDef, ast.AsyncFunctionDef, ast.Await)):
            raise ScriptError(f"Zeile {node.lineno}: {type(node).__name__} ist gesperrt")
    return compile(tree, "<Cadi>", "exec")


# Diese Datensammlungen darf ein Skript benutzen; es sieht darin nur, was es selbst angelegt hat.
DATA = ("objects", "meshes", "curves", "metaballs", "lattices", "materials", "collections", "textures", "node_groups")


def _snapshot():
    return {name: {item.as_pointer() for item in getattr(bpy.data, name)} for name in DATA + ("scenes",)}


class _Collection:
    __slots__ = ("_c", "_old")

    def __init__(self, collection, old):
        self._c, self._old = collection, old

    def _mine(self):
        return [item for item in self._c if item.as_pointer() not in self._old]

    def __iter__(self):
        return iter(self._mine())

    def __len__(self):
        return len(self._mine())

    def __contains__(self, key):
        return self.get(key) is not None if isinstance(key, str) else key in self._mine()

    def __getitem__(self, key):
        if isinstance(key, str):
            item = self.get(key)
            if item is None:
                raise KeyError(f"„{key}“ gibt es nicht")
            return item
        return self._mine()[key]

    def get(self, key, default=None):
        return next((item for item in self._mine() if item.name == key), default)

    def keys(self):
        return [item.name for item in self._mine()]

    def values(self):
        return self._mine()

    def items(self):
        return [(item.name, item) for item in self._mine()]

    def new(self, *args, **kwargs):
        return self._c.new(*args, **kwargs)

    def new_from_object(self, *args, **kwargs):
        return self._c.new_from_object(*args, **kwargs)

    def remove(self, item, **kwargs):
        if item.as_pointer() in self._old:
            raise PermissionError("Fremde Daten werden nicht gelöscht")
        self._c.remove(item, **kwargs)


def _sandbox(old):
    data = types.SimpleNamespace(**{name: _Collection(getattr(bpy.data, name), old[name]) for name in DATA})
    ops = types.SimpleNamespace(**{name: getattr(bpy.ops, name) for name in ALLOWED_OPS})
    fake = types.SimpleNamespace(data=data, ops=ops, context=bpy.context, types=bpy.types)
    modules = {"bpy": fake, "bmesh": bmesh, "math": math, "random": random, "mathutils": mathutils}

    def importer(name, globals=None, locals=None, fromlist=(), level=0):
        if name not in ALLOWED_IMPORTS:
            raise ImportError(f"import {name} ist gesperrt")
        if fromlist and "." in name:
            return getattr(mathutils, name.split(".")[1])
        return modules[name.split(".")[0]]

    return {"__builtins__": {**BUILTINS, "__import__": importer}, "__name__": "cadi", **modules}


class _Watchdog:
    """Bricht Endlosschleifen im Skript ab."""

    def __init__(self, seconds):
        self.timer = threading.Timer(seconds, self._stop)
        self.timer.daemon = True
        self.thread = threading.get_ident()
        self.guard = threading.Lock()
        self.active = False

    def _stop(self):
        try:
            import ctypes
            with self.guard:
                if self.active:
                    ctypes.pythonapi.PyThreadState_SetAsyncExc(ctypes.c_ulong(self.thread), ctypes.py_object(KeyboardInterrupt))
        except Exception as error:
            print("Cadi: Zeitgrenze nicht verfügbar:", error)

    def __enter__(self):
        self.active = True
        self.timer.start()

    def __exit__(self, *args):
        with self.guard:
            self.active = False
        self.timer.cancel()


# ---------------------------------------------------------------- Formen übergeben

def _read_stl(data):
    count = struct.unpack_from("<I", data, 80)[0]
    if len(data) != 84 + 50 * count or count == 0:
        raise ScriptError("Das übergebene Teil ist keine gültige STL")
    mesh = bpy.data.meshes.new("Teil")
    bm = bmesh.new()
    try:
        known = {}
        for i in range(count):
            p = struct.unpack_from("<9f", data, 84 + 50 * i + 12)
            corners = []
            for k in (0, 3, 6):
                key = p[k:k + 3]
                if key not in known:
                    known[key] = bm.verts.new(key)
                corners.append(known[key])
            if len(set(corners)) == 3:
                try:
                    bm.faces.new(corners)
                except ValueError:
                    pass  # doppeltes Dreieck
        bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
        # Zusammengehörige ebene Flächen verbinden, damit „Kanten rund“ echte Kanten findet.
        bmesh.ops.dissolve_limit(bm, angle_limit=math.radians(0.5), verts=bm.verts, edges=bm.edges)
        bm.to_mesh(mesh)
    finally:
        bm.free()
    return mesh


def _finished_mesh(obj):
    """Netz mit angewendeten Modifikatoren in Weltkoordinaten."""
    evaluated = obj.evaluated_get(bpy.context.evaluated_depsgraph_get())
    mesh = bpy.data.meshes.new_from_object(evaluated)
    mesh.transform(obj.matrix_world)
    if obj.matrix_world.determinant() < 0:
        mesh.flip_normals()
    return mesh


def _clean(mesh):
    """Verschweißt Punkte, richtet Flächen nach außen und zählt offene Kanten."""
    bm = bmesh.new()
    try:
        bm.from_mesh(mesh)
        bmesh.ops.remove_doubles(bm, verts=bm.verts, dist=1e-4)
        bmesh.ops.dissolve_degenerate(bm, edges=bm.edges, dist=1e-5)
        loose = [v for v in bm.verts if not v.link_faces]
        if loose:
            bmesh.ops.delete(bm, geom=loose, context="VERTS")
        bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
        bmesh.ops.triangulate(bm, faces=bm.faces)
        bad = sum(1 for e in bm.edges if len(e.link_faces) != 2)
        bm.to_mesh(mesh)
        return bad
    finally:
        bm.free()


def _union(meshes, scene):
    """Verbindet mehrere Körper zu einem sauberen Körper."""
    helpers = []
    for i, mesh in enumerate(meshes):
        o = bpy.data.objects.new(f"CadiKoerper{i}", mesh)
        scene.collection.objects.link(o)
        helpers.append(o)
    base = helpers[0]
    for other in helpers[1:]:
        m = base.modifiers.new("Verbinden", "BOOLEAN")
        m.operation, m.solver, m.object = "UNION", "EXACT", other
    bpy.context.view_layer.update()
    return _finished_mesh(base)


def _stl_bytes(mesh):
    mesh.calc_loop_triangles()
    triangles = mesh.loop_triangles
    if len(triangles) > MAX_TRIANGLES:
        raise ScriptError(f"Das Modell hat {len(triangles)} Dreiecke, höchstens {MAX_TRIANGLES} sind erlaubt. Weniger Unterteilungen verwenden")
    points = [v.co.copy() for v in mesh.vertices]
    out = [b"\0" * 80, struct.pack("<I", len(triangles))]
    for t in triangles:
        a, b, c = (points[i] for i in t.vertices)
        n = (b - a).cross(c - a)
        if n.length > 0:
            n.normalize()
        out.append(struct.pack("<12fH", *n, *a, *b, *c, 0))
    return b"".join(out)


def _view_override():
    window = bpy.context.window or next(iter(bpy.context.window_manager.windows), None)
    if window is None:
        return {}
    override = {"window": window}
    for area in window.screen.areas:
        if area.type == "VIEW_3D":
            override["area"] = area
            override["region"] = next((r for r in area.regions if r.type == "WINDOW"), None)
            break
    return override


def _build(code, part):
    """Führt das Skript in einer eigenen Szene aus. Das offene Blender-Projekt bleibt unverändert."""
    program = _check_script(code)
    window = bpy.context.window or next(iter(bpy.context.window_manager.windows), None)
    old_scene = window.scene if window else bpy.context.scene
    active = getattr(bpy.context, "object", None)
    if active is not None and active.mode != "OBJECT":
        raise UserHint("Blender ist gerade im Bearbeitungsmodus. Wechsle dort oben links in den Objektmodus und versuch es nochmal.")
    old = _snapshot()
    scene = None
    try:
        scene = bpy.data.scenes.new("CadiArbeit")
        if window:
            window.scene = scene
        with bpy.context.temp_override(**{**_view_override(), "scene": scene, "view_layer": scene.view_layers[0]}):
            names = _sandbox(old)
            if part is not None:
                obj = bpy.data.objects.new("Teil", _read_stl(part))
                scene.collection.objects.link(obj)
                bpy.context.view_layer.objects.active = obj
                obj.select_set(True)
                bpy.context.view_layer.update()
                names["teil"] = obj
            try:
                with _Watchdog(MAX_SECONDS):
                    exec(program, names)
            except KeyboardInterrupt:
                raise ScriptError(f"Das Skript lief länger als {MAX_SECONDS} Sekunden. Einfacher bauen")
            except ScriptError:
                raise
            except Exception as error:
                line = next((f.lineno for f in reversed(traceback.extract_tb(error.__traceback__)) if f.filename == "<Cadi>"), "?")
                raise ScriptError(f"Zeile {line}: {type(error).__name__}: {error}")
            current = bpy.context.view_layer.objects.active
            if current is not None and current.mode != "OBJECT":
                bpy.ops.object.mode_set(mode="OBJECT")
            bpy.context.view_layer.update()
            sources = [o for o in scene.objects if o.type in {"MESH", "CURVE", "FONT", "SURFACE", "META"} and not o.hide_render and not o.hide_viewport]
            # Bei Metabällen steckt das ganze Netz im ersten Objekt der Gruppe.
            meshes = [m for m in (_finished_mesh(o) for o in sources) if len(m.polygons)]
            if not meshes:
                raise ScriptError("Das Skript hat keinen Körper erzeugt (nichts Sichtbares mit Flächen in der Szene)")
            for m in meshes:
                bad = _clean(m)
                if bad:
                    raise ScriptError(f"Ein Körper ist nicht geschlossen ({bad} offene oder mehrfach benutzte Kanten). Flächen brauchen Dicke, Öffnungen müssen verschlossen sein")
            result = meshes[0]
            if len(meshes) > 1:
                result = _union(meshes, scene)
                bad = _clean(result)
                if bad:
                    raise ScriptError(f"Die Körper ließen sich nicht sauber verbinden ({bad} fehlerhafte Kanten). Körper deutlicher überlappen lassen")
            if not len(result.polygons):
                raise ScriptError("Nach dem Verbinden ist nichts übrig geblieben")
            return _stl_bytes(result)
    finally:
        if window:
            window.scene = old_scene
        _remove_new(old)


def _remove_new(old):
    for name in ("objects", "scenes") + tuple(n for n in DATA if n != "objects"):
        collection = getattr(bpy.data, name)
        for item in [i for i in collection if i.as_pointer() not in old[name]]:
            try:
                collection.remove(item)
            except Exception as error:
                print("Cadi: Aufräumen:", name, error)


# ---------------------------------------------------------------- Aufträge

class Job:
    def __init__(self, code, part):
        self.id = secrets.token_hex(8)
        self.code, self.part = code, part
        self.state = "wartet"
        self.result = b""
        self.error = ""


def _tick():
    """Läuft im Hauptablauf von Blender; nur dort darf Blender verändert werden."""
    global _beat, _done
    _beat = time.monotonic()
    if _server is None:
        return None
    try:
        job = _jobs.get_nowait()
    except queue.Empty:
        return TICK
    job.state = "arbeitet"
    try:
        job.result = _build(job.code, job.part)
        _done += 1
        state = "fertig"
    except ScriptError as error:
        job.error, state = str(error), "skriptfehler"
    except UserHint as error:
        job.error, state = str(error), "hinweis"
    except Exception as error:
        traceback.print_exc()
        job.error, state = f"{type(error).__name__}: {error}", "skriptfehler"
    job.code = job.part = None
    job.state = state
    _beat = time.monotonic()
    return TICK


class Handler(BaseHTTPRequestHandler):
    timeout = 60

    def _send(self, code, body, kind="application/json"):
        data = body if isinstance(body, bytes) else (json.dumps(body, ensure_ascii=False) + "\n").encode()
        self.send_response(code)
        self.send_header("Content-Type", kind)
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def _allowed(self):
        global _wrong
        if self.headers.get("Host", "").split(":")[0] != HOST:
            self._send(403, {"fehler": "nur auf diesem Gerät erlaubt"})
            return False
        with _lock:
            if _wrong >= MAX_WRONG_CODES:
                self._send(423, {"fehler": "Zu viele falsche Codes. Erzeuge in Blender beim Cadi-Add-on einen neuen Code."})
                return False
            if hmac.compare_digest(self.headers.get("X-Cadi-Code", "").encode(), _code.encode()):
                _wrong = 0
                return True
            _wrong += 1
        self._send(401, {"fehler": "Der Zugangscode stimmt nicht"})
        return False

    def do_GET(self):
        if self.path == "/ping":
            self._send(200, {
                "blender": bpy.app.version_string,
                "addon": ".".join(map(str, bl_info["version"])),
                "sekunden_seit_letztem_takt": round(time.monotonic() - _beat, 1),
                "auftraege_fertig": _done,
            })
        elif self.path == "/hallo":
            if self._allowed():
                self._send(200, {"ok": True})
        elif self.path.startswith("/ergebnis/"):
            if not self._allowed():
                return
            job = _results.get(self.path.rsplit("/", 1)[1])
            if job is None:
                self._send(404, {"fehler": "Diesen Auftrag gibt es nicht mehr"})
            elif job.state == "fertig":
                self._send(200, job.result, "model/stl")
            elif job.state in ("skriptfehler", "hinweis"):
                self._send(422 if job.state == "skriptfehler" else 409, {"fehler": job.error})
            else:
                self._send(202, {"stand": job.state})
        else:
            self._send(404, {"fehler": "unbekannt"})

    def do_POST(self):
        if not self._allowed():
            self.close_connection = True
            return
        try:
            size = int(self.headers.get("Content-Length", "0"))
        except ValueError:
            size = 0
        if self.path != "/auftrag" or not 0 < size <= MAX_BODY:
            self.close_connection = True
            self._send(400, {"fehler": "Auftrag nicht lesbar oder zu groß"})
            return
        try:
            data = json.loads(self.rfile.read(size))
            code = data["skript"]
            part = base64.b64decode(data["teil"], validate=True) if data.get("teil") else None
            if not isinstance(code, str):
                raise TypeError
        except Exception:
            self._send(400, {"fehler": "Auftrag nicht lesbar"})
            return
        job = Job(code, part)
        with _lock:
            _results[job.id] = job
            for old in list(_results)[:-4]:
                del _results[old]
        _jobs.put(job)
        self._send(202, {"id": job.id})

    def log_message(self, *args):
        pass


def start():
    global _server, _status, _beat
    if _server is not None:
        return
    try:
        _server = ThreadingHTTPServer((HOST, PORT), Handler)
    except OSError as error:
        _status = f"Fehler: {error}"
        return
    _server.daemon_threads = True
    threading.Thread(target=_server.serve_forever, name="Cadi", daemon=True).start()
    _beat = time.monotonic()
    _status = "bereit"
    if not bpy.app.timers.is_registered(_tick):
        bpy.app.timers.register(_tick, first_interval=TICK, persistent=True)


def stop():
    global _server, _status
    server, _server = _server, None
    _status = "gestoppt"
    if bpy.app.timers.is_registered(_tick):
        bpy.app.timers.unregister(_tick)
    if server is not None:
        server.shutdown()
        server.server_close()


def _remember():
    """Android beendet Blender ohne Nachfrage; deshalb gleich merken, dass das Add-on an ist."""
    try:
        bpy.ops.wm.save_userpref()
    except Exception as error:
        print("Cadi: Einstellungen nicht gespeichert:", error)
    return None


# ---------------------------------------------------------------- Oberfläche

def _draw(layout):
    layout.label(text="Verbindung: " + _status)
    row = layout.row()
    row.scale_y = 1.6
    row.label(text=f"Zugangscode:  {_code[:4]} {_code[4:]}")
    layout.label(text="Diesen Code in CADslicebuilder unter Cadi > Einstellungen eintragen.")
    row = layout.row()
    row.operator("cadi.toggle", text="Stoppen" if _server is not None else "Starten")
    row.operator("cadi.new_code", text="Neuer Code")


class CADI_OT_toggle(bpy.types.Operator):
    bl_idname = "cadi.toggle"
    bl_label = "Verbindung starten/stoppen"

    def execute(self, context):
        stop() if _server is not None else start()
        return {"FINISHED"}


class CADI_OT_new_code(bpy.types.Operator):
    bl_idname = "cadi.new_code"
    bl_label = "Neuer Zugangscode"

    def execute(self, context):
        _new_code()
        return {"FINISHED"}


class CADI_Preferences(bpy.types.AddonPreferences):
    bl_idname = __name__

    def draw(self, context):
        _draw(self.layout)


class CADI_PT_panel(bpy.types.Panel):
    bl_label = "Cadi"
    bl_idname = "CADI_PT_panel"
    bl_space_type = "VIEW_3D"
    bl_region_type = "UI"
    bl_category = "Cadi"

    def draw(self, context):
        _draw(self.layout)
        self.layout.label(text=f"Fertige Aufträge: {_done}")


CLASSES = (CADI_OT_toggle, CADI_OT_new_code, CADI_Preferences, CADI_PT_panel)


def register():
    for cls in CLASSES:
        bpy.utils.register_class(cls)
    _load_code()
    start()
    bpy.app.timers.register(_remember, first_interval=2.0)


def unregister():
    stop()
    if bpy.app.timers.is_registered(_remember):
        bpy.app.timers.unregister(_remember)
    for cls in reversed(CLASSES):
        bpy.utils.unregister_class(cls)


if __name__ == "__main__":
    register()
