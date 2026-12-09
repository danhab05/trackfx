"""
TrackFX : monoplace modélisée dans Blender (script Python) — F1 2026 aux formes et aux couleurs de la Red Bull RB22.

Règlement 2026 : empattement 3,4 m, largeur 1,9 m, roues de 18 pouces (pneus avant 280 mm, arrière 375 mm),
ailerons avant et arrière à deux éléments (aéro active), plus de beam wing. Formes de la RB : nez long et bas,
pontons très creusés dessous (undercut) avec une rampe qui plonge vers le fond, prise d'air triangulaire au-dessus
du pilote, petit aileron requin, capot moteur très serré ; surfaces lissées (subdivision).
Livrée : bleu nuit mat, rouge et jaune aux emplacements de la RB, logos Red Bull, Oracle et Ford en décalcomanies
(projet personnel, non commercial).

Le script :
  - exporte en OBJ + MTL les fichiers lus par le jeu (src/main/resources/trackfx/models/) ;
  - enregistre la scène éditable (blender/trackfx_car.blend) ;
  - rend un aperçu (blender/preview.png).

Repère Blender : X vers l'avant, Y vers la gauche, Z vers le haut ; origine au sol, au milieu des essieux.
Le jeu convertit vers son repère au chargement (render/ObjModel, render/CarModel).

Lancement (depuis la racine du projet) :
  blender --background --python blender/build_car.py
Les matériaux portent des noms que le jeu reconnaît : "livery" et "livery_dark" prennent la couleur choisie
dans les options (bleu nuit RB22 par défaut) ; les autres gardent la couleur définie ici.
"""
import math
import os

import bmesh
import bpy
from mathutils import Matrix, Vector
from mathutils.bvhtree import BVHTree

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
MODELS = os.path.join(ROOT, "src", "main", "resources", "trackfx", "models")
BLEND = os.path.join(ROOT, "blender", "trackfx_car.blend")
PREVIEW = os.path.join(ROOT, "blender", "preview.png")

# Géométrie partagée avec le jeu (render/CarModel.java) : règlement 2026.
AXLE_X = 1.7          # demi-empattement (3,4 m)
TRACK_HALF = 0.78     # demi-voie (largeur hors tout 1,9 m)
FRONT_R, FRONT_W = 0.36, 0.28
REAR_R, REAR_W = 0.36, 0.375
RIM_R = 0.2286        # jante de 18 pouces

bpy.ops.wm.read_factory_settings(use_empty=True)
scene = bpy.context.scene


# ---------------------------------------------------------------------------------------------- matériaux

def srgb_to_linear(c):
    return c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4


def material(name, hex_color, rough=0.5, metal=0.0):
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
    "livery": material("livery", "#1c2850", 0.55),       # bleu nuit mat de la RB (réglable dans le jeu)
    "livery_dark": material("livery_dark", "#101833", 0.55),
    "accent": material("accent", "#d6203e", 0.4),        # rouge RB
    "yellow": material("rb_yellow", "#f5c400", 0.35),    # jaune RB
    "carbon": material("carbon", "#15171c", 0.4, 0.1),
    "cockpit": material("cockpit", "#0b0b0e", 0.6),
    "helmet": material("helmet", "#21336e", 0.25),
    "visor": material("visor", "#15151e", 0.1, 0.6),
    "tyre": material("tyre", "#1a1a1c", 0.85),
    "band": material("band", "#e3202b", 0.5),            # tendres : bande rouge sur le flanc
    "rim": material("rim", "#1d1f23", 0.35, 0.5),
    "rim_detail": material("rim_detail", "#9aa0a8", 0.3, 0.8),
    "disc": material("disc", "#3a3633", 0.6, 0.2),
}



def link(obj, collection):
    collection.objects.link(obj)
    return obj


def new_collection(name):
    c = bpy.data.collections.new(name)
    scene.collection.children.link(c)
    return c


def finish(bm, name, mat, collection, smooth=False, sharp_angle=35):
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    me = bpy.data.meshes.new(name)
    bm.to_mesh(me)
    bm.free()
    me.materials.append(mat)
    if smooth:
        for p in me.polygons:
            p.use_smooth = True
        me.set_sharp_from_angle(angle=math.radians(sharp_angle))
    return link(bpy.data.objects.new(name, me), collection)


# ---------------------------------------------------------------------------------------------- primitives

def superellipse(x, yc, zc, hy, hz, n=20, p=3.2):
    """Section arrondie (super-ellipse) dans le plan x = cste."""
    pts = []
    for k in range(n):
        t = 2 * math.pi * k / n
        c, s = math.cos(t), math.sin(t)
        y = yc + hy * math.copysign(abs(c) ** (2 / p), c)
        z = zc + hz * math.copysign(abs(s) ** (2 / p), s)
        pts.append(Vector((x, y, z)))
    return pts


def loft(name, sections, mat, collection, smooth=True):
    """Volume passant par des sections successives (même nombre de points), fermé aux deux bouts."""
    bm = bmesh.new()
    rings = [[bm.verts.new(p) for p in sec] for sec in sections]
    n = len(rings[0])
    for a, b in zip(rings, rings[1:]):
        for k in range(n):
            k2 = (k + 1) % n
            bm.faces.new((a[k], a[k2], b[k2], b[k]))
    bm.faces.new(list(reversed(rings[0])))
    bm.faces.new(rings[-1])
    return finish(bm, name, mat, collection, smooth)


def body_sections(spec, yc=0.0, p=3.2, n=20):
    """spec : (x, demi-largeur, z bas, z haut)."""
    return [superellipse(x, yc, (zb + zt) / 2, hw, (zt - zb) / 2, n, p) for x, hw, zb, zt in spec]


def box(name, center, size, mat, collection, rot=(0, 0, 0), bevel=0.0):
    """Pavé de dimensions size (pleines) centré en center, tourné (degrés, X puis Y puis Z)."""
    bm = bmesh.new()
    bmesh.ops.create_cube(bm, size=1.0)
    bmesh.ops.scale(bm, vec=Vector(size), verts=bm.verts)
    r = Matrix.Rotation(math.radians(rot[2]), 4, "Z") @ Matrix.Rotation(math.radians(rot[1]), 4, "Y") @ Matrix.Rotation(math.radians(rot[0]), 4, "X")
    bmesh.ops.transform(bm, matrix=r, verts=bm.verts)
    bmesh.ops.translate(bm, vec=Vector(center), verts=bm.verts)
    if bevel > 0:
        bmesh.ops.bevel(bm, geom=list(bm.edges), offset=bevel, segments=1, affect="EDGES")
    return finish(bm, name, mat, collection)


def plate(name, outline_xz, y0, y1, mat, collection):
    """Plaque verticale (profil dans le plan XZ) entre y0 et y1 : aileron requin, dérives."""
    bm = bmesh.new()
    a = [bm.verts.new((x, y0, z)) for x, z in outline_xz]
    b = [bm.verts.new((x, y1, z)) for x, z in outline_xz]
    n = len(outline_xz)
    bm.faces.new(a)
    bm.faces.new(list(reversed(b)))
    for k in range(n):
        k2 = (k + 1) % n
        bm.faces.new((a[k], b[k], b[k2], a[k2]))
    return finish(bm, name, mat, collection)


def wing(name, x_le, chord, z, span_y0, span_y1, pitch_deg, thick, mat, collection):
    """Élément d'aileron : profil aminci (bord d'attaque arrondi) entre y0 et y1, incliné de pitch (bord de
    fuite relevé si pitch > 0)."""
    prof = []
    for k in range(8):
        t = k / 7
        prof.append((t, thick * (0.5 + 0.5 * math.sin(math.pi * min(1, t * 1.6))) * (1 - 0.7 * t)))
    upper = [(x, h) for x, h in prof]
    lower = [(x, -h * 0.35) for x, h in reversed(prof)]
    outline = upper + lower[1:-1]
    a = math.radians(pitch_deg)
    pts = []
    for t, h in outline:
        # (dx, dz) relatifs au bord d'attaque, dx vers l'arrière ; rotation dans le plan XZ autour du bord
        # d'attaque, qui relève le bord de fuite de chord * sin(pitch).
        dx, dz = -t * chord, h
        pts.append((x_le + dx * math.cos(a) + dz * math.sin(a), z - dx * math.sin(a) + dz * math.cos(a)))
    return plate(name, pts, span_y0, span_y1, mat, collection)


def rod(name, p0, p1, r, mat, collection, segs=8):
    """Bras de suspension : cylindre entre deux points."""
    p0, p1 = Vector(p0), Vector(p1)
    d = p1 - p0
    bm = bmesh.new()
    bmesh.ops.create_cone(bm, cap_ends=True, segments=segs, radius1=r, radius2=r, depth=d.length)
    rot = d.to_track_quat("Z", "Y").to_matrix().to_4x4()
    bmesh.ops.transform(bm, matrix=Matrix.Translation((p0 + p1) / 2) @ rot, verts=bm.verts)
    return finish(bm, name, mat, collection, smooth=True, sharp_angle=60)


def tube(name, points, radius, mat, collection):
    """Tube lisse (courbe de Bézier avec épaisseur) converti en maillage : halo."""
    cu = bpy.data.curves.new(name, "CURVE")
    cu.dimensions = "3D"
    cu.bevel_depth = radius
    cu.bevel_resolution = 2
    cu.resolution_u = 8
    cu.use_fill_caps = True
    sp = cu.splines.new("BEZIER")
    sp.bezier_points.add(len(points) - 1)
    for bp, p in zip(sp.bezier_points, points):
        bp.co = p
        bp.handle_left_type = bp.handle_right_type = "AUTO"
    tmp = bpy.data.objects.new(name + "_courbe", cu)
    collection.objects.link(tmp)
    dg = bpy.context.evaluated_depsgraph_get()
    me = bpy.data.meshes.new_from_object(tmp.evaluated_get(dg))
    bpy.data.objects.remove(tmp)
    me.materials.clear()
    me.materials.append(mat)
    for p in me.polygons:
        p.use_smooth = True
    return link(bpy.data.objects.new(name, me), collection)


def ellipsoid(name, center, radii, mat, collection, segs=16, rings=10):
    bm = bmesh.new()
    bmesh.ops.create_uvsphere(bm, u_segments=segs, v_segments=rings, radius=1.0)
    bmesh.ops.scale(bm, vec=Vector(radii), verts=bm.verts)
    bmesh.ops.translate(bm, vec=Vector(center), verts=bm.verts)
    return finish(bm, name, mat, collection, smooth=True, sharp_angle=80)


def mirrored(fn):
    """Appelle fn(s, suffixe) pour les côtés gauche (s = +1) et droit (s = -1)."""
    for s, suf in ((1, "G"), (-1, "D")):
        fn(s, suf)




def subsurf(obj, levels=2):
    """Lissage par subdivision (Catmull-Clark), appliqué à l'export."""
    mod = obj.modifiers.new("Lissage", "SUBSURF")
    mod.levels = levels
    mod.render_levels = levels
    return obj


def airfoil(x_le, y, chord, z, pitch_deg, thick, n=12):
    """Profil d'aile dans le plan y = cste : extrados bombé, intrados plus plat, bord de fuite relevé si pitch > 0."""
    prof = [(k / (n - 1), thick * (0.5 + 0.5 * math.sin(math.pi * min(1, (k / (n - 1)) * 1.6))) * (1 - 0.75 * k / (n - 1))) for k in range(n)]
    outline = [(t, h) for t, h in prof] + [(t, -h * 0.3) for t, h in reversed(prof)][1:-1]
    a = math.radians(pitch_deg)
    pts = []
    for t, h in outline:
        dx, dz = -t * chord, h
        pts.append(Vector((x_le + dx * math.cos(a) + dz * math.sin(a), y, z - dx * math.sin(a) + dz * math.cos(a))))
    return pts


def span_wing(name, stations, mat, collection, levels=1):
    """Élément d'aileron construit section par section le long de l'envergure : stations = [(y, x_le, corde, z,
    incidence, épaisseur), ...] ; permet les ailerons galbés (bout relevé, corde variable)."""
    secs = [airfoil(x, y, c, z, p, t) for y, x, c, z, p, t in stations]
    bm = bmesh.new()
    rings = [[bm.verts.new(p) for p in s] for s in secs]
    n = len(rings[0])
    for a, b in zip(rings, rings[1:]):
        for k in range(n):
            k2 = (k + 1) % n
            bm.faces.new((a[k], a[k2], b[k2], b[k]))
    bm.faces.new(list(reversed(rings[0])))
    bm.faces.new(rings[-1])
    o = finish(bm, name, mat, collection, smooth=True, sharp_angle=50)
    return subsurf(o, levels) if levels else o


def blade(name, p0, p1, width, thick, mat, collection):
    """Bras de suspension caréné : section ellipse aplatie (profil aérodynamique), large dans le plan horizontal."""
    p0, p1 = Vector(p0), Vector(p1)
    d = p1 - p0
    bm = bmesh.new()
    bmesh.ops.create_cone(bm, cap_ends=True, segments=10, radius1=1, radius2=1, depth=d.length)
    bmesh.ops.scale(bm, vec=(width / 2, thick / 2, 1), verts=bm.verts)
    rot = d.to_track_quat("Z", "Y").to_matrix().to_4x4()
    # Aplatir dans le plan horizontal : la grande dimension suit l'horizontale perpendiculaire au bras.
    bmesh.ops.transform(bm, matrix=Matrix.Translation((p0 + p1) / 2) @ rot, verts=bm.verts)
    return finish(bm, name, mat, collection, smooth=True, sharp_angle=70)


def sloft(name, sections, mat, collection, levels=2):
    o = loft(name, sections, mat, collection, smooth=True)
    return subsurf(o, levels)


# ---------------------------------------------------------------------------------------------- carrosserie

body = new_collection("Carrosserie")

# Coque : nez long et bas, cockpit, capot moteur très serré jusqu'à la structure arrière (x, demi-largeur, z bas, z haut).
sloft("Coque", body_sections([
    (-2.52, 0.040, 0.250, 0.330),
    (-2.36, 0.070, 0.215, 0.385),
    (-2.05, 0.120, 0.180, 0.480),
    (-1.65, 0.185, 0.160, 0.610),
    (-1.15, 0.235, 0.140, 0.680),
    (-0.65, 0.300, 0.125, 0.745),
    (-0.25, 0.345, 0.120, 0.700),
    (0.15, 0.355, 0.120, 0.660),
    (0.55, 0.310, 0.120, 0.655),
    (0.95, 0.265, 0.125, 0.620),
    (1.35, 0.215, 0.135, 0.545),
    (1.75, 0.170, 0.145, 0.465),
    (2.15, 0.128, 0.155, 0.385),
    (2.50, 0.088, 0.170, 0.310),
    (2.74, 0.058, 0.185, 0.268),
    (2.84, 0.030, 0.200, 0.250),
], p=2.7, n=32), M["livery"], body)

# Pointe du nez jaune et bande rouge du nez (emplacements de la livrée RB).
ellipsoid("Nez_jaune", (2.80, 0, 0.226), (0.07, 0.042, 0.032), M["yellow"], body, 24, 12)
sloft("Nez_bande", body_sections([
    (2.50, 0.091, 0.168, 0.313), (2.56, 0.084, 0.171, 0.302), (2.62, 0.077, 0.175, 0.292),
], p=2.7, n=32), M["accent"], body, 1)

# Habitacle, appuie-tête, volant, casque et visière.
ellipsoid("Habitacle", (0.25, 0, 0.655), (0.42, 0.24, 0.05), M["cockpit"], body, 32, 12)
ellipsoid("Appuie_tete", (-0.10, 0, 0.70), (0.12, 0.27, 0.06), M["livery_dark"], body, 24, 10)
box("Volant", (0.50, 0, 0.66), (0.04, 0.22, 0.10), M["carbon"], body, bevel=0.01)
ellipsoid("Casque", (0.08, 0, 0.79), (0.135, 0.122, 0.13), M["helmet"], body, 32, 16)
ellipsoid("Casque_bande", (0.08, 0, 0.79), (0.137, 0.124, 0.06), M["accent"], body, 32, 8)
ellipsoid("Visiere", (0.165, 0, 0.805), (0.065, 0.105, 0.036), M["visor"], body, 24, 10)

# Halo peint, arceau fin fixé derrière le pilote et sur un pilier central.
tube("Halo", [(-0.16, 0.27, 0.69), (-0.08, 0.28, 0.89), (0.20, 0.24, 0.97), (0.46, 0.0, 0.97),
              (0.20, -0.24, 0.97), (-0.08, -0.28, 0.89), (-0.16, -0.27, 0.69)], 0.028, M["livery_dark"], body)
tube("Halo_pilier", [(0.46, 0.0, 0.97), (0.56, 0.0, 0.85), (0.62, 0.0, 0.70)], 0.026, M["livery_dark"], body)

# Prise d'air triangulaire au-dessus du pilote (arceau de sécurité) qui se fond dans le capot moteur.
sloft("Prise_air", body_sections([
    (-0.95, 0.10, 0.62, 0.70),
    (-0.60, 0.11, 0.66, 0.90),
    (-0.32, 0.10, 0.70, 1.01),
    (-0.14, 0.085, 0.74, 1.02),
], p=2.2, n=32), M["livery"], body, 1)
sloft("Entree_air", body_sections([(-0.105, 0.075, 0.80, 0.985), (-0.11, 0.07, 0.81, 0.975)], p=2.0, n=32), M["cockpit"], body, 1)

# Petit aileron requin (2026) avec un filet rouge.
plate("Aileron_requin", [(-0.70, 0.95), (-1.85, 0.74), (-1.85, 0.56), (-0.80, 0.82)], -0.006, 0.006, M["livery"], body)
plate("Requin_rouge", [(-0.72, 0.915), (-1.86, 0.71), (-1.86, 0.66), (-0.76, 0.875)], -0.0075, 0.0075, M["accent"], body)


# Pontons de la RB : entrée d'air haute en « boîte aux lettres », dessous très creusé (undercut), dessus qui plonge
# en rampe vers l'arrière ; (x, centre y, z bas, z haut, demi-largeur).
def sidepod(s, suf):
    spec = [(0.92, 0.60, 0.47, 0.61, 0.20), (0.82, 0.63, 0.35, 0.625, 0.24), (0.52, 0.64, 0.26, 0.605, 0.26),
            (0.12, 0.62, 0.195, 0.565, 0.26), (-0.28, 0.58, 0.155, 0.49, 0.24), (-0.68, 0.52, 0.13, 0.395, 0.21),
            (-1.08, 0.43, 0.12, 0.305, 0.16), (-1.45, 0.31, 0.12, 0.225, 0.09)]
    # Sections intermédiaires (moyennes) pour une courbe propre sans subdivision ; section carrée aux angles
    # arrondis : arêtes nettes, comme les pontons de la RB.
    dense = []
    for a, b in zip(spec, spec[1:]):
        dense.append(a)
        dense.append(tuple((u + v) / 2 for u, v in zip(a, b)))
    dense.append(spec[-1])
    secs = [superellipse(x, s * yc, (zb + zt) / 2, hy, (zt - zb) / 2, 48, 5.0) for x, yc, zb, zt, hy in dense]
    loft("Ponton_" + suf, secs, M["livery"], body)
    # Entrée d'air sombre en retrait.
    sloft("Entree_ponton_" + suf, [superellipse(0.925, s * 0.60, 0.515, 0.16, 0.095, 32, 3.0),
                                   superellipse(0.915, s * 0.60, 0.515, 0.15, 0.088, 32, 3.0)], M["cockpit"], body, 1)
    # Bas de ponton rouge (livrée RB) le long de l'undercut, et ouïes de refroidissement sur le dessus.
    tube("Bas_rouge_" + suf, [(0.80, s * 0.84, 0.36), (0.40, s * 0.88, 0.26), (0.00, s * 0.86, 0.22),
                              (-0.45, s * 0.80, 0.19), (-0.95, s * 0.66, 0.16)], 0.03, M["accent"], body)
    for k in range(5):
        x = -0.15 - k * 0.09
        box("Ouie_%s_%d" % (suf, k), (x, s * 0.62, 0.535 - k * 0.022), (0.035, 0.16, 0.012), M["cockpit"], body, rot=(0, -12, 0))


mirrored(sidepod)

# Fond plat (2026 : plus plat, bords relevés), bord d'attaque, diffuseur et ses ailettes.
sloft("Fond_plat", body_sections([
    (-2.20, 0.56, 0.032, 0.062),
    (-1.85, 0.72, 0.032, 0.062),
    (-1.30, 0.86, 0.032, 0.062),
    (0.80, 0.86, 0.032, 0.062),
    (1.20, 0.62, 0.035, 0.065),
    (1.38, 0.30, 0.040, 0.070),
], p=10, n=32), M["carbon"], body, 1)
for s in (1, -1):
    plate("Bord_fond_%d" % s, [(0.75, 0.06), (-1.6, 0.06), (-1.6, 0.11), (0.6, 0.09)], s * 0.855 - 0.006, s * 0.855 + 0.006, M["carbon"], body)
plate("Diffuseur", [(-1.85, 0.062), (-2.55, 0.33), (-2.55, 0.29), (-1.85, 0.035)], -0.52, 0.52, M["carbon"], body)
for k, y in enumerate((-0.50, -0.17, 0.17, 0.50)):
    plate("Ailette_diffuseur_%d" % k, [(-1.9, 0.065), (-2.55, 0.35), (-2.55, 0.12), (-1.9, 0.04)], y - 0.007, y + 0.007, M["carbon"], body)

# Aileron avant 2026 : plan principal galbé (bout relevé vers la dérive), volet mobile, dérives et supports du nez.
for s, suf in ((1, "G"), (-1, "D")):
    st = [(0.10, 2.97, 0.36, 0.072, 3, 0.03), (0.40, 2.96, 0.38, 0.078, 4, 0.032), (0.65, 2.94, 0.37, 0.095, 7, 0.032),
          (0.80, 2.92, 0.34, 0.125, 11, 0.03), (0.875, 2.90, 0.31, 0.16, 15, 0.028)]
    span_wing("Aileron_AV_" + suf, [(s * y, x, c, z, p, t) for y, x, c, z, p, t in st], M["livery"], body, 0)
    fl = [(0.17, 2.67, 0.22, 0.155, 22, 0.022), (0.50, 2.65, 0.24, 0.165, 26, 0.022), (0.76, 2.63, 0.22, 0.20, 31, 0.02),
          (0.865, 2.62, 0.19, 0.235, 36, 0.018)]
    span_wing("Volet_AV_" + suf, [(s * y, x, c, z, p, t) for y, x, c, z, p, t in fl], M["accent"], body, 0)
    plate("Derive_AV_" + suf, [(2.99, 0.04), (2.99, 0.17), (2.86, 0.27), (2.50, 0.29), (2.42, 0.20), (2.42, 0.04)],
          s * 0.88 - 0.008, s * 0.88 + 0.008, M["livery"], body)
    plate("Pied_derive_" + suf, [(2.95, 0.03), (2.45, 0.03), (2.45, 0.05), (2.95, 0.05)], s * 0.80, s * 0.88, M["carbon"], body)
span_wing("Aileron_AV_centre", [(-0.11, 2.97, 0.34, 0.068, 2, 0.026), (0.11, 2.97, 0.34, 0.068, 2, 0.026)], M["carbon"], body, 0)
for k, y in enumerate((-0.06, 0.06)):
    plate("Support_nez_%d" % k, [(2.78, 0.085), (2.80, 0.20), (2.60, 0.20), (2.56, 0.085)], y - 0.005, y + 0.005, M["carbon"], body)


# Aileron arrière 2026 : dérives galbées (liseré jaune), plan principal en cuillère, volet mobile rouge, col de cygne.
def rear_endplate(s, suf):
    plate("Derive_AR_" + suf, [(-2.16, 0.38), (-2.16, 1.00), (-2.26, 1.09), (-2.74, 1.10), (-2.82, 1.02), (-2.82, 0.38)],
          s * 0.50 - 0.01, s * 0.50 + 0.01, M["livery"], body)
    plate("Lisere_derive_" + suf, [(-2.26, 1.09), (-2.74, 1.10), (-2.74, 1.06), (-2.27, 1.055)], s * 0.50 - 0.012, s * 0.50 + 0.012, M["yellow"], body)


mirrored(rear_endplate)
span_wing("Aileron_AR_principal", [(-0.49, -2.30, 0.38, 0.90, -9, 0.045), (0.0, -2.30, 0.40, 0.875, -11, 0.048),
                                   (0.49, -2.30, 0.38, 0.90, -9, 0.045)], M["livery"], body, 0)
span_wing("Volet_AR", [(-0.49, -2.40, 0.25, 1.01, -30, 0.028), (0.0, -2.40, 0.26, 0.995, -32, 0.03),
                       (0.49, -2.40, 0.25, 1.01, -30, 0.028)], M["accent"], body, 0)
for y in (-0.08, 0.08):
    plate("Col_de_cygne_%s" % y, [(-2.36, 0.40), (-2.44, 0.88), (-2.54, 0.88), (-2.50, 0.40)], y - 0.008, y + 0.008, M["carbon"], body)
box("Structure_AR", (-2.55, 0, 0.29), (0.10, 0.10, 0.10), M["carbon"], body, bevel=0.02)
box("Feu_pluie", (-2.62, 0, 0.29), (0.02, 0.10, 0.05), M["band"], body)


# Rétroviseurs carénés sur leur bras profilé.
def mirror(s, suf):
    blade("Bras_retro_" + suf, (0.70, s * 0.30, 0.64), (0.72, s * 0.46, 0.74), 0.05, 0.012, M["livery"], body)
    ellipsoid("Retroviseur_" + suf, (0.72, s * 0.49, 0.75), (0.05, 0.10, 0.045), M["livery"], body, 24, 12)
    box("Miroir_" + suf, (0.685, s * 0.49, 0.75), (0.004, 0.17, 0.07), M["visor"], body)


mirrored(mirror)


# Suspensions carénées (triangles profilés, tirant / poussant) jusqu'aux porte-moyeux.
def suspension(s, suf):
    for ax, hubr, name in ((AXLE_X, FRONT_R, "AV"), (-AXLE_X, REAR_R, "AR")):
        hub_y = s * (TRACK_HALF - 0.13)
        up, lo = hubr + 0.12, hubr - 0.12
        inner = 0.20 if ax > 0 else 0.16
        blade("Triangle_sup_%s_%s_1" % (name, suf), (ax - 0.32, s * inner, up + 0.07), (ax, hub_y, up), 0.06, 0.016, M["carbon"], body)
        blade("Triangle_sup_%s_%s_2" % (name, suf), (ax + 0.20, s * inner, up + 0.05), (ax, hub_y, up), 0.06, 0.016, M["carbon"], body)
        blade("Triangle_inf_%s_%s_1" % (name, suf), (ax - 0.36, s * inner, 0.23), (ax, hub_y, lo), 0.06, 0.016, M["carbon"], body)
        blade("Triangle_inf_%s_%s_2" % (name, suf), (ax + 0.24, s * inner, 0.21), (ax, hub_y, lo), 0.06, 0.016, M["carbon"], body)
        blade("Biellette_%s_%s" % (name, suf), (ax - 0.04, hub_y * 0.94, lo + 0.03), (ax - 0.16, s * inner, up + 0.14), 0.035, 0.014, M["carbon"], body)
        rod("Biellette_dir_%s_%s" % (name, suf), (ax + 0.10, s * inner, 0.30), (ax + 0.08, hub_y, hubr), 0.011, M["carbon"], body)
        rod("Porte_moyeu_%s_%s" % (name, suf), (ax, hub_y, lo - 0.02), (ax, hub_y, up + 0.02), 0.04, M["carbon"], body, 10)


mirrored(suspension)


# ---------------------------------------------------------------------------------------------- logos

LOGOS = os.path.join(ROOT, "src", "main", "resources", "trackfx", "textures", "logos")


def logo_material(name):
    """Matériau "decal_<logo>" : image du logo (fond transparent) ; le jeu charge textures/logos/<logo>.png."""
    m = bpy.data.materials.new("decal_" + name)
    m.use_nodes = True
    nt = m.node_tree
    bsdf = nt.nodes["Principled BSDF"]
    tex = nt.nodes.new("ShaderNodeTexImage")
    tex.image = bpy.data.images.load(os.path.join(LOGOS, name + ".png"))
    tex.extension = "CLIP"
    nt.links.new(tex.outputs["Color"], bsdf.inputs["Base Color"])
    nt.links.new(tex.outputs["Alpha"], bsdf.inputs["Alpha"])
    bsdf.inputs["Roughness"].default_value = 0.45
    for attr, value in (("surface_render_method", "BLENDED"), ("blend_method", "BLEND")):
        if hasattr(m, attr):
            try:
                setattr(m, attr, value)
            except TypeError:
                pass
    return m


LOGO_MATS = {n: logo_material(n) for n in ("rb_emblem", "rb_text", "oracle", "ford")}


def decal(name, logo, targets, center, d, u, width, nu=28, nv=10, offset=0.006):
    """Décalcomanie : grille projetée selon d sur la carrosserie lissée (objets targets), décollée de 6 mm.
    u : sens de lecture du logo (droite du spectateur) ; hauteur d'après les proportions de l'image."""
    img = LOGO_MATS[logo].node_tree.nodes["Image Texture"].image
    height = width * img.size[1] / img.size[0]
    bpy.context.view_layer.update()
    dg = bpy.context.evaluated_depsgraph_get()
    trees = []
    for t in targets:
        o = bpy.data.objects[t]
        trees.append((BVHTree.FromObject(o, dg), o.matrix_world, o.matrix_world.inverted()))
    D = Vector(d).normalized()
    U = Vector(u).normalized()
    V = (-D).cross(U).normalized()
    C = Vector(center)
    bm = bmesh.new()
    uvl = bm.loops.layers.uv.new("UVMap")
    grid = {}
    for j in range(nv + 1):
        for i in range(nu + 1):
            p = C + U * ((i / nu - 0.5) * width) + V * ((j / nv - 0.5) * height)
            best = None
            for tree, mw, inv in trees:
                o_loc = inv @ (p - D * 1.5)
                d_loc = (inv.to_3x3() @ D).normalized()
                hit, nrm, _, dist = tree.ray_cast(o_loc, d_loc, 3.0)
                if hit is not None and (best is None or dist < best[2]):
                    n_w = (mw.to_3x3().inverted().transposed() @ nrm).normalized()
                    best = (mw @ hit, n_w, dist)
            if best is not None:
                n_w = best[1] if best[1].dot(D) < 0 else -best[1]
                grid[(i, j)] = bm.verts.new(best[0] + n_w * offset)
    for j in range(nv):
        for i in range(nu):
            ids = ((i, j), (i + 1, j), (i + 1, j + 1), (i, j + 1))
            vs = [grid.get(k) for k in ids]
            if any(v is None for v in vs):
                continue
            f = bm.faces.new(vs)
            for loop, (a, b) in zip(f.loops, ids):
                loop[uvl].uv = (a / nu, b / nv)
    missed = (nu + 1) * (nv + 1) - len(grid)
    if missed:
        print("logo %s : %d points hors carrosserie" % (name, missed))
    me = bpy.data.meshes.new(name)
    bm.to_mesh(me)
    bm.free()
    me.materials.append(LOGO_MATS[logo])
    for p in me.polygons:
        p.use_smooth = True
    return link(bpy.data.objects.new(name, me), body)


# Livrée Oracle Red Bull Racing 2026 (moteur Ford) : taureaux sur le capot moteur et le nez, ORACLE sur les pontons
# et le volet arrière, Red Bull sur les dérives arrière, ovale Ford sur la prise d'air.
for s, suf in ((1, "G"), (-1, "D")):
    side, read = (0, -s, 0), (-s, 0, 0)  # vers la carrosserie ; sens de lecture vu de ce côté
    decal("Logo_capot_" + suf, "rb_emblem", ["Coque"], (-0.84, 0, 0.53), side, read, 0.60)
    decal("Logo_ponton_" + suf, "oracle", ["Ponton_" + suf], (0.30, 0, 0.405), side, read, 0.62)
    decal("Logo_derive_" + suf, "rb_text", ["Derive_AR_" + suf], (-2.49, 0, 0.80), side, read, 0.50)
    decal("Logo_ford_" + suf, "ford", ["Prise_air"], (-0.46, 0, 0.86), side, read, 0.19, nu=12, nv=6)
decal("Logo_nez", "rb_emblem", ["Coque"], (2.12, 0, 0.5), (0, 0, -1), (0, -1, 0), 0.21, nu=16, nv=8)
decal("Logo_volet_AR", "oracle", ["Volet_AR"], (-2.52, 0, 1.05), (0.5, 0, -0.866), (0, -1, 0), 0.78, nu=32, nv=6)


# ---------------------------------------------------------------------------------------------- roues

def build_wheel(name, radius, width, collection):
    """Roue de 18 pouces centrée à l'origine, axe le long de Y : pneu au flanc bombé (profil tourné), bande de
    couleur des tendres, jante à dix branches, disque de frein et écrou central."""
    w = width
    side_h = radius - RIM_R  # hauteur du flanc
    prof = [(RIM_R + 0.01, -w / 2 + 0.02), (RIM_R + side_h * 0.45, -w / 2 - 0.004), (radius - 0.03, -w / 2 + 0.006),
            (radius - 0.004, -w / 2 + 0.04), (radius, -w / 2 + 0.08), (radius, w / 2 - 0.08), (radius - 0.004, w / 2 - 0.04),
            (radius - 0.03, w / 2 - 0.006), (RIM_R + side_h * 0.45, w / 2 + 0.004), (RIM_R + 0.01, w / 2 - 0.02)]
    bm = bmesh.new()
    vs = [bm.verts.new((r, y, 0)) for r, y in prof]
    es = [bm.edges.new((vs[k], vs[(k + 1) % len(vs)])) for k in range(len(vs))]
    bmesh.ops.spin(bm, geom=vs + es, cent=(0, 0, 0), axis=(0, 1, 0), angle=2 * math.pi, steps=48, use_merge=True)
    bmesh.ops.remove_doubles(bm, verts=bm.verts, dist=1e-5)
    parts = [finish(bm, name + "_pneu", M["tyre"], collection, smooth=True, sharp_angle=60)]

    # Bandes de couleur sur les deux flancs.
    bm = bmesh.new()
    for side in (-1, 1):
        y = side * (w / 2 + 0.006)
        r0, r1 = RIM_R + side_h * 0.55, RIM_R + side_h * 0.68
        inner = [bm.verts.new((r0 * math.cos(a), y, r0 * math.sin(a))) for a in [2 * math.pi * k / 48 for k in range(48)]]
        outer = [bm.verts.new((r1 * math.cos(a), y, r1 * math.sin(a))) for a in [2 * math.pi * k / 48 for k in range(48)]]
        for k in range(48):
            k2 = (k + 1) % 48
            bm.faces.new((inner[k], inner[k2], outer[k2], outer[k]))
    parts.append(finish(bm, name + "_bande", M["band"], collection))

    # Jante : couronne, dix branches, moyeu ; disque de frein derrière.
    bm = bmesh.new()
    bmesh.ops.create_cone(bm, cap_ends=False, segments=48, radius1=RIM_R + 0.01, radius2=RIM_R + 0.01, depth=w - 0.04)
    bmesh.ops.rotate(bm, verts=bm.verts, cent=(0, 0, 0), matrix=Matrix.Rotation(math.radians(90), 3, "X"))
    parts.append(finish(bm, name + "_jante", M["rim"], collection, smooth=True, sharp_angle=40))
    for side in (-1, 1):
        yy = side * (w / 2 - 0.035)
        for k in range(10):
            a = 2 * math.pi * k / 10
            rm = RIM_R * 0.55
            parts.append(box("%s_branche_%d_%d" % (name, side, k), (rm * math.cos(a), yy, rm * math.sin(a)), (RIM_R * 0.92, 0.012, 0.024),
                             M["rim"], collection, rot=(0, -math.degrees(a), 0)))
        bm = bmesh.new()
        bmesh.ops.create_cone(bm, cap_ends=True, segments=24, radius1=0.07, radius2=0.07, depth=0.03)
        bmesh.ops.rotate(bm, verts=bm.verts, cent=(0, 0, 0), matrix=Matrix.Rotation(math.radians(90), 3, "X"))
        bmesh.ops.translate(bm, vec=(0, yy, 0), verts=bm.verts)
        parts.append(finish(bm, "%s_moyeu_%d" % (name, side), M["rim"], collection, smooth=True, sharp_angle=40))
    bm = bmesh.new()
    bmesh.ops.create_cone(bm, cap_ends=True, segments=36, radius1=RIM_R - 0.03, radius2=RIM_R - 0.03, depth=0.035)
    bmesh.ops.rotate(bm, verts=bm.verts, cent=(0, 0, 0), matrix=Matrix.Rotation(math.radians(90), 3, "X"))
    parts.append(finish(bm, name + "_disque", M["disc"], collection, smooth=True, sharp_angle=40))
    bm = bmesh.new()
    bmesh.ops.create_cone(bm, cap_ends=True, segments=12, radius1=0.035, radius2=0.035, depth=w + 0.01)
    bmesh.ops.rotate(bm, verts=bm.verts, cent=(0, 0, 0), matrix=Matrix.Rotation(math.radians(90), 3, "X"))
    parts.append(finish(bm, name + "_ecrou", M["rim_detail"], collection, smooth=True, sharp_angle=40))
    return parts


wheels = new_collection("Roues")
front_parts = build_wheel("Roue_AV", FRONT_R, FRONT_W, wheels)
rear_parts = build_wheel("Roue_AR", REAR_R, REAR_W, wheels)


# ---------------------------------------------------------------------------------------------- export

def export(objs, filename, uv=False):
    bpy.ops.object.select_all(action="DESELECT")
    for o in objs:
        o.select_set(True)
    bpy.context.view_layer.objects.active = objs[0]
    bpy.ops.wm.obj_export(filepath=os.path.join(MODELS, filename), export_selected_objects=True,
                          forward_axis="Y", up_axis="Z", export_uv=uv, export_normals=True,
                          export_materials=True, export_triangulated_mesh=True, apply_modifiers=True,
                          path_mode="STRIP")


os.makedirs(MODELS, exist_ok=True)
export(list(body.objects), "car_body.obj", uv=True)  # UV : logos
export(front_parts, "wheel_front.obj")
export(rear_parts, "wheel_rear.obj")

tris = sum(len(p.vertices) - 2 for o in body.objects for p in o.data.polygons)
print("carrosserie : %d objets, %d triangles" % (len(body.objects), tris))

# ---------------------------------------------------------------------------------------------- scène éditable + aperçu

# Les roues de la scène .blend sont des copies liées placées sur la voiture (l'export garde la roue à l'origine).
placed = new_collection("Roues_placees")
for parts, x, r in ((front_parts, AXLE_X, FRONT_R), (rear_parts, -AXLE_X, REAR_R)):
    for s in (1, -1):
        for p in parts:
            c = p.copy()
            c.location = (x, s * TRACK_HALF * (1 if x > 0 else 1.03), r)
            placed.objects.link(c)
wheels.hide_render = True
bpy.context.view_layer.layer_collection.children["Roues"].hide_viewport = True

bpy.ops.mesh.primitive_plane_add(size=40, location=(0, 0, 0))
ground = bpy.context.active_object
ground.name = "Sol_apercu"
ground.data.materials.append(material("sol", "#6b6e73", 0.9))

cam_data = bpy.data.cameras.new("Camera")
cam_data.lens = 50
cam = bpy.data.objects.new("Camera", cam_data)
scene.collection.objects.link(cam)
cam.location = (6.2, 4.6, 2.4)
direction = Vector((0.1, 0, 0.35)) - cam.location
cam.rotation_euler = direction.to_track_quat("-Z", "Y").to_euler()
scene.camera = cam

sun_data = bpy.data.lights.new("Soleil", "SUN")
sun_data.energy = 4.0
sun = bpy.data.objects.new("Soleil", sun_data)
sun.rotation_euler = (math.radians(50), math.radians(10), math.radians(140))
scene.collection.objects.link(sun)
world = bpy.data.worlds.new("Ciel")
world.use_nodes = True
world.node_tree.nodes["Background"].inputs["Color"].default_value = (0.55, 0.68, 0.85, 1)
world.node_tree.nodes["Background"].inputs["Strength"].default_value = 0.8
scene.world = world

scene.render.resolution_x = 1600
scene.render.resolution_y = 900
scene.render.film_transparent = False
scene.render.filepath = PREVIEW
for engine in ("BLENDER_EEVEE_NEXT", "BLENDER_EEVEE", "BLENDER_WORKBENCH"):
    try:
        scene.render.engine = engine
        break
    except TypeError:
        continue
try:
    bpy.ops.render.render(write_still=True)
    print("aperçu :", PREVIEW, "(", scene.render.engine, ")")
except Exception as e:  # rendu impossible sans carte graphique : on garde le reste
    print("aperçu non rendu :", e)

bpy.ops.wm.save_as_mainfile(filepath=BLEND)
print("scène :", BLEND)
