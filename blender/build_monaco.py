"""
TrackFX : monuments de Monaco modélisés dans Blender (script Python).

Construit, à leurs proportions réelles :
  - le Casino de Monte-Carlo (façade sur la place : pavillon central à colonnes et horloge, tours jumelles à dômes
    impériaux, ailes à arcades et fenêtres cintrées, balustrade, combles en cuivre vert-de-gris) ;
  - un palace Belle Époque (Hôtel de Paris, Café de Paris : arcades en pierre, balcons en fer forgé, rotonde
    d'angle à dôme, mansarde d'ardoise à lucarnes) ;
  - la chapelle Sainte-Dévote (nef enduite d'ocre, portail en pierre et rosace, clocher, abside, tuiles) ;
  - le Palais princier (corps de logis, tours et parapets crénelés).
Chaque monument est exporté en OBJ + MTL avec ses coordonnées de texture (projection en mètres, 1 unité = 3 m)
dans src/main/resources/trackfx/models/monaco/ ; le jeu le pose sur l'emprise OpenStreetMap du bâtiment réel,
façade tournée vers la piste, et applique les textures photographiques selon le nom des matériaux :
plaster_* (enduit), stone_* (pierre de taille), roof_tiles, roof_slate, roof_copper, gold, glass, iron, door.

Repère : X vers l'avant (la façade principale regarde +X), Y vers la gauche, Z vers le haut, origine au sol au
centre de l'emprise. Les soubassements descendent sous le sol (Z < 0) pour les terrains en pente.

Lancement (depuis la racine du projet) :
  blender --background --python blender/build_monaco.py
"""
import math
import os

import bmesh
import bpy
from mathutils import Vector

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "src", "main", "resources", "trackfx", "models", "monaco")
BLEND = os.path.join(ROOT, "blender", "monaco_landmarks.blend")
PREVIEW = os.path.join(ROOT, "blender", "monaco_preview.png")
UV_TILE = 3.0

bpy.ops.wm.read_factory_settings(use_empty=True)
scene = bpy.context.scene


def srgb_to_linear(c):
    return c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4


def material(name, hex_color, rough=0.6, metal=0.0):
    h = hex_color.lstrip("#")
    rgb = [srgb_to_linear(int(h[i:i + 2], 16) / 255) for i in (0, 2, 4)]
    m = bpy.data.materials.new(name)
    m.use_nodes = True
    bsdf = m.node_tree.nodes["Principled BSDF"]
    bsdf.inputs["Base Color"].default_value = (*rgb, 1)
    bsdf.inputs["Roughness"].default_value = rough
    bsdf.inputs["Metallic"].default_value = metal
    m.diffuse_color = (*rgb, 1)
    return m


M = {
    "ochre": material("plaster_ochre", "#d9bf88"),
    "cream": material("plaster_cream", "#ebe0c9"),
    "chapel": material("plaster_chapel", "#dcae74"),
    "palace": material("plaster_palace", "#ece0c4"),
    "stone": material("stone_cream", "#efe4cc"),
    "stone_w": material("stone_white", "#f4efe4"),
    "copper": material("roof_copper", "#6f9a8a", 0.4, 0.3),
    "slate": material("roof_slate", "#5c6168", 0.5),
    "tiles": material("roof_tiles", "#b8634a", 0.7),
    "gold": material("gold", "#c9a64a", 0.25, 0.9),
    "glass": material("glass", "#26323d", 0.1, 0.2),
    "iron": material("iron", "#2a2826", 0.5, 0.4),
    "door": material("door", "#4a3322", 0.6),
}


def new_collection(name):
    c = bpy.data.collections.new(name)
    scene.collection.children.link(c)
    return c


def box_uv(bm):
    """Coordonnées de texture en mètres, projetées selon l'axe dominant de chaque face."""
    uv = bm.loops.layers.uv.verify()
    for f in bm.faces:
        n = f.normal
        ax = max(range(3), key=lambda i: abs(n[i]))
        for loop in f.loops:
            co = loop.vert.co
            if ax == 2:
                u, v = co.x, co.y
            elif ax == 0:
                u, v = co.y, co.z
            else:
                u, v = co.x, co.z
            loop[uv].uv = (u / UV_TILE, v / UV_TILE)


def finish(bm, name, mat, col, smooth=False):
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    bm.normal_update()
    box_uv(bm)
    me = bpy.data.meshes.new(name)
    bm.to_mesh(me)
    bm.free()
    me.materials.append(mat)
    if smooth:
        for p in me.polygons:
            p.use_smooth = True
        me.set_sharp_from_angle(angle=math.radians(40))
    o = bpy.data.objects.new(name, me)
    col.objects.link(o)
    return o


def box(name, x0, x1, y0, y1, z0, z1, mat, col):
    bm = bmesh.new()
    v = [bm.verts.new(p) for p in ((x0, y0, z0), (x1, y0, z0), (x1, y1, z0), (x0, y1, z0),
                                    (x0, y0, z1), (x1, y0, z1), (x1, y1, z1), (x0, y1, z1))]
    for f in ((0, 3, 2, 1), (4, 5, 6, 7), (0, 1, 5, 4), (1, 2, 6, 5), (2, 3, 7, 6), (3, 0, 4, 7)):
        bm.faces.new([v[i] for i in f])
    return finish(bm, name, mat, col)


def cyl(name, cx, cy, r, z0, z1, mat, col, segs=24, smooth=True):
    bm = bmesh.new()
    bot = [bm.verts.new((cx + r * math.cos(2 * math.pi * k / segs), cy + r * math.sin(2 * math.pi * k / segs), z0)) for k in range(segs)]
    top = [bm.verts.new((v.co.x, v.co.y, z1)) for v in bot]
    for k in range(segs):
        j = (k + 1) % segs
        bm.faces.new((bot[k], bot[j], top[j], top[k]))
    bm.faces.new(list(reversed(bot)))
    bm.faces.new(top)
    return finish(bm, name, mat, col, smooth)


def revolve(name, cx, cy, profile, mat, col, segs=24):
    """Solide de révolution : profile = [(rayon, z), ...] de bas en haut (dômes, lanternes, rotondes)."""
    bm = bmesh.new()
    rings = []
    for r, z in profile:
        rings.append([bm.verts.new((cx + r * math.cos(2 * math.pi * k / segs), cy + r * math.sin(2 * math.pi * k / segs), z)) for k in range(segs)])
    for a, b in zip(rings, rings[1:]):
        for k in range(segs):
            j = (k + 1) % segs
            if a[k].co != a[j].co or b[k].co != b[j].co:
                try:
                    bm.faces.new((a[k], a[j], b[j], b[k]))
                except ValueError:
                    pass
    bmesh.ops.remove_doubles(bm, verts=bm.verts, dist=1e-4)
    return finish(bm, name, mat, col, smooth=True)


def imperial_dome(name, cx, cy, z0, r, h, mat, col):
    """Dôme « à l'impériale » des tours du Casino : galbe renflé puis pointe."""
    prof = []
    for i in range(13):
        t = i / 12
        rr = r * (1.0 + 0.18 * math.sin(math.pi * t * 0.9)) * (1 - t ** 1.6)
        prof.append((max(rr, 0.0), z0 + h * t))
    return revolve(name, cx, cy, prof, mat, col)


def hip(name, cx, cy, sx, sy, z0, h, mat, col):
    """Toit en croupe (ou pavillon) sur un rectangle centré (cx, cy) de côtés sx (X) et sy (Y)."""
    bm = bmesh.new()
    hx, hy = sx / 2, sy / 2
    if abs(sx - sy) < 1e-3:  # plan carré : toit pavillon en pointe
        a = [bm.verts.new((cx - hx, cy - hy, z0)), bm.verts.new((cx + hx, cy - hy, z0)), bm.verts.new((cx + hx, cy + hy, z0)), bm.verts.new((cx - hx, cy + hy, z0))]
        apex = bm.verts.new((cx, cy, z0 + h))
        for k in range(4):
            bm.faces.new((a[k], a[(k + 1) % 4], apex))
        bm.faces.new(list(reversed(a)))
        return finish(bm, name, mat, col)
    a = [bm.verts.new((cx - hx, cy - hy, z0)), bm.verts.new((cx + hx, cy - hy, z0)), bm.verts.new((cx + hx, cy + hy, z0)), bm.verts.new((cx - hx, cy + hy, z0))]
    if sx >= sy:
        r = (sx - sy) / 2
        p1, p2 = bm.verts.new((cx - r, cy, z0 + h)), bm.verts.new((cx + r, cy, z0 + h))
        faces = [(a[0], a[1], p2, p1), (a[1], a[2], p2), (a[2], a[3], p1, p2), (a[3], a[0], p1)]
    else:
        r = (sy - sx) / 2
        p1, p2 = bm.verts.new((cx, cy - r, z0 + h)), bm.verts.new((cx, cy + r, z0 + h))
        faces = [(a[0], a[1], p1), (a[1], a[2], p2, p1), (a[2], a[3], p2), (a[3], a[0], p1, p2)]
    for f in faces:
        if len(set(v.co.to_tuple(4) for v in f)) == len(f):
            bm.faces.new(f)
    bm.faces.new(list(reversed(a)))
    return finish(bm, name, mat, col)


def mansard(name, x0, x1, y0, y1, z0, h, inset, mat, top_mat, col):
    """Comble à la Mansart : brisis raide (h, retrait inset), terrasson presque plat."""
    bm = bmesh.new()
    lo = [bm.verts.new(p) for p in ((x0, y0, z0), (x1, y0, z0), (x1, y1, z0), (x0, y1, z0))]
    hi = [bm.verts.new(p) for p in ((x0 + inset, y0 + inset, z0 + h), (x1 - inset, y0 + inset, z0 + h), (x1 - inset, y1 - inset, z0 + h), (x0 + inset, y1 - inset, z0 + h))]
    for k in range(4):
        j = (k + 1) % 4
        bm.faces.new((lo[k], lo[j], hi[j], hi[k]))
    o = finish(bm, name, mat, col)
    cx, cy = (x0 + x1) / 2, (y0 + y1) / 2
    hip(name + "_terrasson", cx, cy, (x1 - x0) - 2 * inset, (y1 - y0) - 2 * inset, z0 + h, min(1.2, ((x1 - x0) - 2 * inset) * 0.08), top_mat, col)
    return o


def arch_panel(name, axis, sign, plane, uc, z0, w, h, mat, col, offset=0.0, arched=True, segs=10):
    """Panneau plat en forme de baie (rectangle + plein cintre) posé sur une façade.
    axis 'x' : façade perpendiculaire à X (plan x = plane), u = y ; axis 'y' : plan y = plane, u = x."""
    pts = [(uc - w / 2, z0), (uc + w / 2, z0)]
    hr = h - (w / 2 if arched else 0)
    pts.append((uc + w / 2, z0 + hr))
    if arched:
        for k in range(1, segs):
            a = math.pi * k / segs
            pts.append((uc + math.cos(a) * w / 2, z0 + hr + math.sin(a) * w / 2))
    pts.append((uc - w / 2, z0 + hr))
    bm = bmesh.new()
    d = plane + sign * offset
    vs = [bm.verts.new((d, u, z) if axis == "x" else (u, d, z)) for u, z in pts]
    f = bm.faces.new(vs)
    f.normal_update()
    want = Vector((sign, 0, 0)) if axis == "x" else Vector((0, sign, 0))
    if f.normal.dot(want) < 0:
        f.normal_flip()
    bm.normal_update()
    box_uv(bm)
    me = bpy.data.meshes.new(name)
    bm.to_mesh(me)
    bm.free()
    me.materials.append(mat)
    o = bpy.data.objects.new(name, me)
    col.objects.link(o)
    return o


def window(prefix, axis, sign, plane, uc, z0, w, h, col, arched=False, frame=0.35, shutters=None):
    """Fenêtre : encadrement en pierre (en saillie), vitre en retrait, volets éventuels."""
    out = [arch_panel(prefix + "_cadre", axis, sign, plane, uc, z0 - frame * 0.6, w + 2 * frame, h + frame * 1.4, M["stone"], col, 0.06, arched),
           arch_panel(prefix + "_vitre", axis, sign, plane, uc, z0, w, h, M["glass"], col, 0.09, arched)]
    return out


def balustrade(prefix, axis, sign, plane, u0, u1, z, col, depth=0.5, height=1.0):
    """Balustrade en pierre : main courante, socle et balustres (pavés fins)."""
    d0, d1 = (plane, plane + sign * depth) if sign > 0 else (plane + sign * depth, plane)
    objs = []
    if axis == "x":
        objs.append(box(prefix + "_main", d0, d1, u0, u1, z + height - 0.18, z + height, M["stone"], col))
        objs.append(box(prefix + "_socle", d0, d1, u0, u1, z, z + 0.18, M["stone"], col))
        u = u0 + 0.25
        while u < u1 - 0.2:
            objs.append(box(prefix + "_b", d0 + 0.12 * (1 if sign > 0 else 1), d1 - 0.12, u - 0.08, u + 0.08, z + 0.18, z + height - 0.18, M["stone"], col))
            u += 0.45
    else:
        objs.append(box(prefix + "_main", u0, u1, d0, d1, z + height - 0.18, z + height, M["stone"], col))
        objs.append(box(prefix + "_socle", u0, u1, d0, d1, z, z + 0.18, M["stone"], col))
        u = u0 + 0.25
        while u < u1 - 0.2:
            objs.append(box(prefix + "_b", u - 0.08, u + 0.08, d0 + 0.12, d1 - 0.12, z + 0.18, z + height - 0.18, M["stone"], col))
            u += 0.45
    return objs


def column(prefix, x, y, z0, z1, r, col):
    return [cyl(prefix + "_fut", x, y, r, z0 + 0.5, z1 - 0.6, M["stone_w"], col, 12),
            box(prefix + "_base", x - r * 1.4, x + r * 1.4, y - r * 1.4, y + r * 1.4, z0, z0 + 0.5, M["stone"], col),
            box(prefix + "_chap", x - r * 1.5, x + r * 1.5, y - r * 1.5, y + r * 1.5, z1 - 0.6, z1, M["stone"], col)]


def export(col, filename):
    bpy.ops.object.select_all(action="DESELECT")
    objs = list(col.objects)
    for o in objs:
        o.select_set(True)
    bpy.context.view_layer.objects.active = objs[0]
    bpy.ops.wm.obj_export(filepath=os.path.join(OUT, filename), export_selected_objects=True,
                          forward_axis="Y", up_axis="Z", export_uv=True, export_normals=True,
                          export_materials=True, export_triangulated_mesh=True, apply_modifiers=True,
                          path_mode="STRIP")
    tris = sum(len(p.vertices) - 2 for o in objs for p in o.data.polygons)
    print("%s : %d objets, %d triangles" % (filename, len(objs), tris))


# ============================================================================================== Casino
def casino():
    c = new_collection("Casino")
    D, W = 25.0, 33.0  # demi-profondeur, demi-largeur (façade de 66 m sur la place)
    box("corps", -D, D, -W, W, -12, 17, M["ochre"], c)
    box("soubassement", -D - 0.3, D + 0.3, -W - 0.3, W + 0.3, -12, 0.6, M["stone"], c)
    box("corniche", D - 0.2, D + 0.9, -W - 0.9, W + 0.9, 16.2, 17.0, M["stone"], c)
    box("corniche_n", -D - 0.9, D + 0.9, W - 0.2, W + 0.9, 16.2, 17.0, M["stone"], c)
    box("corniche_s", -D - 0.9, D + 0.9, -W - 0.9, -W + 0.2, 16.2, 17.0, M["stone"], c)
    box("cordon", D - 0.1, D + 0.5, -W, W, 5.6, 6.1, M["stone"], c)
    mansard("comble", -D + 0.5, D - 0.5, -W + 0.5, W - 0.5, 17.0, 4.0, 2.4, M["copper"], M["copper"], c)
    # Ailes : arcades au rez-de-chaussée, grandes fenêtres cintrées à l'étage, pilastres.
    for s in (1, -1):
        for k in range(6):
            y = s * (13.5 + k * 3.2)
            arch_panel("arcade_%d_%d" % (s, k), "x", 1, D, y, 0.6, 2.4, 4.4, M["glass"], c, 0.05)
            window("fen_%d_%d" % (s, k), "x", 1, D, y, 7.2, 1.8, 6.0, c, arched=True)
            box("pil_%d_%d" % (s, k), D, D + 0.35, y + 1.45, y + 1.75, 0.6, 16.2, M["stone"], c)
        balustrade("bal_%d" % s, "x", 1, D, s * 11.5 if s > 0 else -W, W if s > 0 else -11.5, 17.0, c)
    # Côtés : fenêtres cintrées.
    for s in (1, -1):
        for k in range(7):
            x = -D + 4 + k * 6.6
            window("fc_%d_%d" % (s, k), "y", s, s * W, x, 7.2, 1.8, 6.0, c, arched=True)
            arch_panel("ac_%d_%d" % (s, k), "y", s, s * W, x, 0.6, 2.4, 4.4, M["glass"], c, 0.05)
    # Pavillon central : grande baie d'entrée, colonnes jumelées, entablement, horloge, attique sculpté.
    box("pavillon", D, D + 4, -11, 11, -12, 22, M["ochre"], c)
    box("pav_corniche", D + 3.6, D + 4.8, -11.5, 11.5, 21.0, 22.0, M["stone"], c)
    arch_panel("porte_cadre", "x", 1, D + 4, 0, 0.6, 8.0, 11.0, M["stone"], c, 0.06)
    arch_panel("porte_vitre", "x", 1, D + 4, 0, 0.6, 6.4, 10.0, M["glass"], c, 0.1)
    arch_panel("porte_bois", "x", 1, D + 4, 0, 0.6, 3.6, 3.8, M["door"], c, 0.12, arched=False)
    for y in (-8.6, -6.6, 6.6, 8.6):
        column("col_%s" % y, D + 4.9, y, 0.6, 12.0, 0.5, c)
    box("entablement", D + 4, D + 5.6, -10.5, 10.5, 12.0, 13.4, M["stone"], c)
    balustrade("bal_pav", "x", 1, D + 4, -10.5, 10.5, 13.4, c, 1.4, 1.1)
    for nm, rad, th, mt, dx in (("horloge_cadre", 1.9, 0.1, M["stone"], 0.0), ("horloge", 1.4, 0.12, M["gold"], 0.05)):
        o = cyl(nm, 0, 0, rad, 0, th, mt, c)  # disque vertical tourné vers la place
        o.rotation_euler = (0, math.radians(90), 0)
        o.location = (D + 4.0 + dx, 0, 17.0)
    box("attique", D + 1, D + 3.4, -7, 7, 22.0, 25.5, M["stone"], c)
    box("cartouche", D + 3.4, D + 3.8, -2.4, 2.4, 22.5, 25.2, M["gold"], c)
    mansard("pav_comble", D - 6, D + 4, -11, 11, 22.0, 3.0, 1.6, M["copper"], M["copper"], c)
    # Tours jumelles : belvédères à arcades, dômes à l'impériale vert-de-gris, lanternes et épis dorés.
    for s in (1, -1):
        y = s * 15.5
        box("tour_%d" % s, D - 5, D + 3, y - 4, y + 4, -12, 27, M["ochre"], c)
        box("tour_cor_%d" % s, D - 5.6, D + 3.6, y - 4.6, y + 4.6, 26.2, 27.4, M["stone"], c)
        box("tour_bandeau_%d" % s, D - 5.3, D + 3.3, y - 4.3, y + 4.3, 18.2, 18.8, M["stone"], c)
        for k, (axis, sign, plane, uc) in enumerate((("x", 1, D + 3, y), ("x", -1, D - 5, y), ("y", 1, y + 4, D - 1), ("y", -1, y - 4, D - 1))):
            window("belv_%d_%d" % (s, k), axis, sign, plane, uc, 19.6, 2.4, 5.6, c, arched=True)
            window("tfen_%d_%d" % (s, k), axis, sign, plane, uc, 8.0, 1.6, 5.0, c, arched=True)
        imperial_dome("dome_%d" % s, D - 1, y, 27.4, 4.3, 6.8, M["copper"], c)
        cyl("lanterne_%d" % s, D - 1, y, 0.8, 33.6, 35.6, M["copper"], c, 12)
        revolve("epi_%d" % s, D - 1, y, [(0.5, 35.6), (0.25, 36.4), (0.35, 36.8), (0.0, 38.2)], M["gold"], c, 10)
    export(c, "casino.obj")
    return c


# ============================================================================================== Palace Belle Époque
def belle_epoque():
    c = new_collection("BelleEpoque")
    D, W = 20.0, 30.0
    box("corps", -D, D, -W, W, -10, 19, M["cream"], c)
    box("rdc", -D - 0.25, D + 0.25, -W - 0.25, W + 0.25, -10, 5.2, M["stone"], c)
    box("corniche", -D - 0.8, D + 0.8, -W - 0.8, W + 0.8, 18.3, 19.1, M["stone"], c)
    box("bandeau", -D - 0.4, D + 0.4, -W - 0.4, W + 0.4, 5.2, 5.7, M["stone"], c)
    mansard("mansarde", -D + 0.4, D - 0.4, -W + 0.4, W - 0.4, 19.1, 4.4, 1.8, M["slate"], M["slate"], c)
    for axis, sign, plane, u0, n in (("x", 1, D, -W + 3, 18), ("y", 1, W, -D + 3, 12), ("y", -1, -W, -D + 3, 12), ("x", -1, -D, -W + 3, 18)):
        for k in range(n):
            uc = u0 + k * 3.2
            if axis == "x" and sign > 0 and uc > W - 9:
                continue  # place de la rotonde
            arch_panel("arc_%s%d_%d" % (axis, sign, k), axis, sign, plane, uc, 0.4, 2.3, 4.2, M["glass"], c, 0.27)
            for f in range(4):
                z = 6.6 + f * 3.0
                window("f_%s%d_%d_%d" % (axis, sign, k, f), axis, sign, plane, uc, z, 1.25, 2.1, c, frame=0.22)
            # Lucarne dans la mansarde.
            if k % 2 == 0:
                if axis == "x":
                    box("luc_%s%d_%d" % (axis, sign, k), plane - sign * 2.2 - 0.6, plane - sign * 2.2 + 0.6, uc - 0.8, uc + 0.8, 19.6, 22.0, M["stone"], c)
                else:
                    box("luc_%s%d_%d" % (axis, sign, k), uc - 0.8, uc + 0.8, plane - sign * 2.2 - 0.6, plane - sign * 2.2 + 0.6, 19.6, 22.0, M["stone"], c)
        # Balcon filant en fer forgé au premier étage.
        if axis == "x":
            d0, d1 = (plane, plane + sign * 1.0) if sign > 0 else (plane - 1.0, plane)
            box("balcon_%s%d" % (axis, sign), d0, d1, -W + 1, W - 9 if sign > 0 else W - 1, 6.1, 6.35, M["stone"], c)
            box("gc_%s%d" % (axis, sign), d1 - 0.05 if sign > 0 else d0, d1 if sign > 0 else d0 + 0.05, -W + 1, W - 9 if sign > 0 else W - 1, 6.35, 7.3, M["iron"], c)
        else:
            d0, d1 = (plane, plane + sign * 1.0) if sign > 0 else (plane - 1.0, plane)
            box("balcon_%s%d" % (axis, sign), -D + 1, D - 1, d0, d1, 6.1, 6.35, M["stone"], c)
            box("gc_%s%d" % (axis, sign), -D + 1, D - 1, d1 - 0.05 if sign > 0 else d0, d1 if sign > 0 else d0 + 0.05, 6.35, 7.3, M["iron"], c)
    # Rotonde d'angle (façade sur la place) : fût cylindrique, fenêtres, dôme et lanterne.
    rx, ry, rr = D - 1.5, W - 4.5, 6.5
    cyl("rotonde", rx, ry, rr, -10, 20.5, M["cream"], c, 32)
    cyl("rot_rdc", rx, ry, rr + 0.25, -10, 5.2, M["stone"], c, 32)
    cyl("rot_corniche", rx, ry, rr + 0.7, 19.6, 20.5, M["stone"], c, 32)
    for k in range(10):
        a = math.radians(-60 + k * 18)
        px, py = rx + math.cos(a) * (rr + 0.05), ry + math.sin(a) * (rr + 0.05)
        for f in range(4):
            box("rf_%d_%d" % (k, f), px - 0.12, px + 0.12, py - 0.5, py + 0.5, 6.6 + f * 3.0, 8.7 + f * 3.0, M["glass"], c)
    revolve("rot_dome", rx, ry, [(rr + 0.3, 20.5), (rr * 0.95, 22.4), (rr * 0.75, 24.3), (rr * 0.45, 25.7), (rr * 0.12, 26.4), (0, 26.5)], M["slate"], c, 32)
    revolve("rot_lanterne", rx, ry, [(1.0, 26.3), (1.0, 28.0), (0.6, 28.6), (0.0, 30.0)], M["copper"], c, 12)
    export(c, "belle_epoque.obj")
    return c


# ============================================================================================== Chapelle Sainte-Dévote
def chapel():
    c = new_collection("Chapelle")
    L, Wd, H = 9.0, 4.5, 8.5  # demi-longueur de nef, demi-largeur, hauteur des murs
    box("nef", -L, L, -Wd, Wd, -4, H, M["chapel"], c)
    box("soubassement", -L - 0.2, L + 0.2, -Wd - 0.2, Wd + 0.2, -4, 0.8, M["stone"], c)
    # Toit à deux pans (faîtage selon X) et pignon de façade.
    bm = bmesh.new()
    a = [bm.verts.new(p) for p in ((-L - 0.5, -Wd - 0.6, H), (L + 0.6, -Wd - 0.6, H), (L + 0.6, 0, H + 3.6), (-L - 0.5, 0, H + 3.6))]
    b = [bm.verts.new(p) for p in ((-L - 0.5, Wd + 0.6, H), (L + 0.6, Wd + 0.6, H), (L + 0.6, 0, H + 3.6), (-L - 0.5, 0, H + 3.6))]
    bm.faces.new(a)
    bm.faces.new(list(reversed(b)))
    finish(bm, "toit", M["tiles"], c)
    bm = bmesh.new()
    g = [bm.verts.new(p) for p in ((L, -Wd, H), (L, Wd, H), (L, 0, H + 3.3))]
    bm.faces.new(g)
    finish(bm, "pignon", M["chapel"], c)
    bm = bmesh.new()
    g = [bm.verts.new(p) for p in ((-L, -Wd, H), (-L, Wd, H), (-L, 0, H + 3.3))]
    bm.faces.new(g)
    finish(bm, "pignon_ar", M["chapel"], c)
    # Portail en pierre, porte et rosace sur la façade (+X).
    arch_panel("portail", "x", 1, L, 0, 0.8, 3.4, 5.2, M["stone"], c, 0.06)
    arch_panel("porte", "x", 1, L, 0, 0.8, 2.2, 4.2, M["door"], c, 0.1)
    for f in (0.3, 0.5):
        arch_panel("pilastre_%s" % f, "x", 1, L, (1 if f > 0.4 else -1) * 3.6, 0.8, 0.6, 7.2, M["stone"], c, 0.08, arched=False)
    cyl("rosace_cadre", 0, 0, 1.3, 0, 0.12, M["stone"], c, 24)
    bpy.data.objects["rosace_cadre"].rotation_euler = (0, math.radians(90), 0)
    bpy.data.objects["rosace_cadre"].location = (L + 0.02, 0, 7.6)
    cyl("rosace", 0, 0, 0.95, 0, 0.16, M["glass"], c, 24)
    bpy.data.objects["rosace"].rotation_euler = (0, math.radians(90), 0)
    bpy.data.objects["rosace"].location = (L + 0.04, 0, 7.6)
    for s in (1, -1):
        for k in range(3):
            window("fn_%d_%d" % (s, k), "y", s, s * Wd, -5 + k * 5, 3.0, 1.0, 3.2, c, arched=True, frame=0.2)
    # Abside en hémicycle et demi-coupole de tuiles.
    bm = bmesh.new()
    segs = 12
    ring0 = [bm.verts.new((-L - 3.6 * math.sin(math.pi * k / segs), -3.6 * math.cos(math.pi * k / segs), -4)) for k in range(segs + 1)]
    ring1 = [bm.verts.new((v.co.x, v.co.y, H - 1)) for v in ring0]
    for k in range(segs):
        bm.faces.new((ring0[k], ring0[k + 1], ring1[k + 1], ring1[k]))
    finish(bm, "abside", M["chapel"], c, smooth=True)
    bm = bmesh.new()
    apex = bm.verts.new((-L, 0, H + 1.4))
    rim = [bm.verts.new((-L - 3.9 * math.sin(math.pi * k / segs), -3.9 * math.cos(math.pi * k / segs), H - 1)) for k in range(segs + 1)]
    for k in range(segs):
        bm.faces.new((rim[k], rim[k + 1], apex))
    finish(bm, "abside_toit", M["tiles"], c, smooth=True)
    # Clocher carré à baies cintrées, toit pavillon.
    tx, ty = -L + 2.5, Wd + 2.2
    box("clocher", tx - 1.8, tx + 1.8, ty - 1.8, ty + 1.8, -4, 15.5, M["chapel"], c)
    box("cloch_cor", tx - 2.1, tx + 2.1, ty - 2.1, ty + 2.1, 15.2, 15.8, M["stone"], c)
    for axis, sign, plane, uc in (("x", 1, tx + 1.8, ty), ("x", -1, tx - 1.8, ty), ("y", 1, ty + 1.8, tx), ("y", -1, ty - 1.8, tx)):
        window("baie_%s%d" % (axis, sign), axis, sign, plane, uc, 11.6, 1.3, 2.8, c, arched=True, frame=0.2)
    hip("cloch_toit", tx, ty, 4.4, 4.4, 15.8, 3.0, M["tiles"], c)
    cyl("croix_v", tx, ty, 0.07, 18.8, 20.2, M["iron"], c, 6)
    export(c, "chapel.obj")
    return c


# ============================================================================================== Palais princier
def palace():
    c = new_collection("Palais")
    D, W = 22.0, 34.0
    box("corps", -D, D, -W, W, -8, 15, M["palace"], c)
    box("soubassement", -D - 0.3, D + 0.3, -W - 0.3, W + 0.3, -8, 1.0, M["stone"], c)
    box("cordon", -D - 0.3, D + 0.3, -W - 0.3, W + 0.3, 14.4, 15.0, M["stone"], c)

    def crenels(x0, x1, y0, y1, z):
        objs = []
        for (ax, a0, a1, fixed) in (("x", x0, x1, y0), ("x", x0, x1, y1), ("y", y0, y1, x0), ("y", y0, y1, x1)):
            u = a0
            while u < a1 - 0.6:
                if ax == "x":
                    objs.append(box("merlon", u, u + 0.9, fixed - 0.4, fixed + 0.4, z, z + 1.2, M["palace"], c))
                else:
                    objs.append(box("merlon", fixed - 0.4, fixed + 0.4, u, u + 0.9, z, z + 1.2, M["palace"], c))
                u += 1.7
        return objs

    crenels(-D, D, -W, W, 15.0)
    for s in (1, -1):
        y = s * (W - 4)
        box("tour_%d" % s, D - 8, D + 1, y - 4.5, y + 4.5, -8, 22, M["palace"], c)
        box("tour_mach_%d" % s, D - 8.5, D + 1.5, y - 5, y + 5, 21.2, 22.0, M["stone"], c)
        crenels(D - 8.5, D + 1.5, y - 5, y + 5, 22.0)
    box("horloge_tour", D - 3, D + 0.6, -3, 3, 15, 23, M["palace"], c)
    hip("horloge_toit", D - 1.2, 0, 3.6, 6.0, 23, 2.4, M["slate"], c)
    for k in range(16):
        y = -W + 6 + k * 3.6
        if abs(y) < 4 or abs(abs(y) - (W - 4)) < 5:
            continue
        for f in range(3):
            window("pf_%d_%d" % (k, f), "x", 1, D, y, 2.2 + f * 4.0, 1.2, 2.4, c, frame=0.22)
    arch_panel("porte_cadre", "x", 1, D, 0, 1.0, 3.6, 5.4, M["stone"], c, 0.06)
    arch_panel("porte", "x", 1, D, 0, 1.0, 2.6, 4.4, M["door"], c, 0.1)
    export(c, "palace.obj")
    return c


os.makedirs(OUT, exist_ok=True)
cols = [casino(), belle_epoque(), chapel(), palace()]

# ---------------------------------------------------------------------------------------------- scène + aperçu
offsets = [(0, 0), (0, 85), (-55, 40), (0, -95)]
for col, (ox, oy) in zip(cols, offsets):
    for o in col.objects:
        o.location = (o.location.x + ox, o.location.y + oy, o.location.z)

bpy.ops.mesh.primitive_plane_add(size=600, location=(0, 0, 0))
ground = bpy.context.active_object
ground.data.materials.append(material("sol", "#b9b2a4", 0.9))

cam_data = bpy.data.cameras.new("cam")
cam = bpy.data.objects.new("cam", cam_data)
scene.collection.objects.link(cam)
cam.location = (150, 75, 70)
direction = Vector((0, 0, 12)) - cam.location
cam.rotation_euler = direction.to_track_quat("-Z", "Y").to_euler()
cam_data.lens = 32
scene.camera = cam

sun_data = bpy.data.lights.new("soleil", "SUN")
sun_data.energy = 4.5
sun = bpy.data.objects.new("soleil", sun_data)
sun.rotation_euler = (math.radians(50), math.radians(10), math.radians(35))
scene.collection.objects.link(sun)
world = bpy.data.worlds.new("ciel")
world.use_nodes = True
world.node_tree.nodes["Background"].inputs["Color"].default_value = (0.55, 0.7, 0.9, 1)
world.node_tree.nodes["Background"].inputs["Strength"].default_value = 0.9
scene.world = world

scene.render.engine = "BLENDER_EEVEE_NEXT" if "BLENDER_EEVEE_NEXT" in [e.identifier for e in bpy.types.RenderSettings.bl_rna.properties["engine"].enum_items] else "BLENDER_EEVEE"
scene.render.resolution_x, scene.render.resolution_y = 1600, 900
scene.render.filepath = PREVIEW
bpy.ops.render.render(write_still=True)

# Remet les monuments à l'origine dans la scène éditable.
for col, (ox, oy) in zip(cols, offsets):
    for o in col.objects:
        o.location = (o.location.x - ox, o.location.y - oy, o.location.z)
bpy.ops.wm.save_as_mainfile(filepath=BLEND)
print("monuments exportés dans", OUT)
