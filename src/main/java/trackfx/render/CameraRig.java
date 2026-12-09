package trackfx.render;

import javafx.scene.PerspectiveCamera;
import javafx.scene.transform.Affine;
import trackfx.sim.Car;
import trackfx.sim.Track;

/** Caméras : poursuite, poursuite lointaine, embarquée (T-cam), hélico et caméras TV en bord de piste. */
public final class CameraRig {
    public enum Mode {
        CHASE("Poursuite"), FAR("Poursuite lointaine"), COCKPIT("Embarquée"), HELI("Hélico"), TV("Caméras TV");
        public final String label;
        Mode(String label) { this.label = label; }
        public Mode next() { return values()[(ordinal() + 1) % values().length]; }
    }

    public final PerspectiveCamera camera = new PerspectiveCamera(true);
    private final Affine xf = new Affine();
    public Mode mode = Mode.CHASE;
    private double chx = 1, chz = 0;
    private boolean init;
    private double baseFov = 62;
    /** Position lissée de l'œil (caméra poursuite) pour amortir les chocs. */
    private double ex, ey, ez;

    public CameraRig() {
        camera.setNearClip(0.25);
        camera.setFarClip(40000);
        camera.setFieldOfView(baseFov);
        camera.getTransforms().add(xf);
    }

    public void setBaseFov(double fov) { baseFov = fov; }

    public void reset() { init = false; }

    /** Caméra figée (vue de contrôle du mode script) : update ne la déplace plus. */
    public boolean frozen;

    public void update(Car car, Track track, double dt) {
        if (frozen) return;
        double hx = car.hx, hz = car.hz;
        if (!init) { chx = hx; chz = hz; init = true; ex = Double.NaN; }
        // Cap de la caméra : suit celui de la voiture avec un léger retard (sensation de glisse).
        double k = 1 - Math.exp(-dt * (mode == Mode.COCKPIT ? 30 : 7));
        chx += (hx - chx) * k;
        chz += (hz - chz) * k;
        double l = Math.hypot(chx, chz);
        chx /= l;
        chz /= l;
        double x = car.x, y = car.y, z = car.z;
        double fov = baseFov;
        double eyeX, eyeY, eyeZ, tX, tY, tZ;
        switch (mode) {
            case FAR -> {
                eyeX = x - chx * 12.5; eyeY = y + 4.4; eyeZ = z - chz * 12.5;
                tX = x + chx * 6; tY = y + 1.1; tZ = z + chz * 6;
            }
            case COCKPIT -> {
                // T-cam au-dessus de la prise d'air, regard presque horizontal : le nez et les roues avant en bas d'écran.
                eyeX = x - hx * 0.2; eyeY = y + 1.2; eyeZ = z - hz * 0.2;
                tX = x + chx * 30; tY = y + 0.95 + track.slope(car.pos.seg) * 30 * (hx * track.tx[car.pos.seg] + hz * track.tz[car.pos.seg]); tZ = z + chz * 30;
                fov = baseFov + 4;
            }
            case HELI -> {
                eyeX = x - chx * 30; eyeY = y + 34; eyeZ = z - chz * 30;
                tX = x + chx * 8; tY = y; tZ = z + chz * 8;
            }
            case TV -> {
                // Caméra fixe en bord de piste, la plus proche en avant de la voiture ; zoom selon la distance.
                double spacing = 220;
                double sCar = track.s[car.pos.seg];
                int idx = (int) Math.floor((sCar + 60) / spacing);
                // On ne passe à la caméra suivante que lorsqu'elle voit la voiture (virage, entrée du tunnel) ;
                // d'ici là, la précédente la filme de dos. Au plus tard 30 m avant la nouvelle caméra.
                if (tvCur != idx) {
                    double sNext = idx * spacing + spacing * 0.65;
                    int iNext = sampleAt(track, sNext);
                    double[] next = tvSpot(track, iNext, (idx % 2 == 0) ? 1 : -1);
                    if (tvCur != idx - 1 || sCar > sNext - 30 || canSee(track, iNext, next, car.pos.seg, x, y + 0.6, z)) tvCur = idx;
                }
                double sCam = tvCur * spacing + spacing * 0.65;
                int i = sampleAt(track, sCam);
                double[] eye = tvSpot(track, i, (tvCur % 2 == 0) ? 1 : -1);
                eyeX = eye[0]; eyeY = eye[1]; eyeZ = eye[2];
                tX = x; tY = y + 0.6; tZ = z;
                double dist = Math.sqrt((eyeX - x) * (eyeX - x) + (eyeY - y) * (eyeY - y) + (eyeZ - z) * (eyeZ - z));
                fov = Math.max(6, Math.min(55, Math.toDegrees(2 * Math.atan(9 / Math.max(1, dist)))));
            }
            default -> {
                eyeX = x - chx * 7.2; eyeY = y + 2.35; eyeZ = z - chz * 7.2;
                tX = x + chx * 5; tY = y + 0.95; tZ = z + chz * 5;
            }
        }
        if (mode == Mode.CHASE || mode == Mode.FAR || mode == Mode.HELI) {
            if (Double.isNaN(ex)) { ex = eyeX; ey = eyeY; ez = eyeZ; }
            double kp = 1 - Math.exp(-dt * 25);
            ex += (eyeX - ex) * kp; ey += (eyeY - ey) * kp; ez += (eyeZ - ez) * kp;
            eyeX = ex; eyeY = ey; eyeZ = ez;
        } else {
            ex = Double.NaN;
        }
        camera.setFieldOfView(fov);
        lookAt(eyeX, eyeY, eyeZ, tX, tY, tZ);
    }

    /** Caméra libre (vue d'ensemble, menus). */
    public void lookAt(double eyeX, double eyeY, double eyeZ, double tX, double tY, double tZ) {
        // Repère JavaFX : (x, -y, -z).
        double Ex = eyeX, Ey = -eyeY, Ez = -eyeZ;
        double fx = tX - eyeX, fy = -(tY - eyeY), fz = -(tZ - eyeZ);
        double fl = Math.sqrt(fx * fx + fy * fy + fz * fz);
        if (fl < 1e-9) return;
        fx /= fl; fy /= fl; fz /= fl;
        // r = bas x f, avec bas = (0, 1, 0).
        double rx = fz, ry = 0, rz = -fx;
        double rl = Math.sqrt(rx * rx + rz * rz);
        if (rl < 1e-9) { rx = 1; rz = 0; rl = 1; }
        rx /= rl; rz /= rl;
        // d = f x r
        double dx = fy * rz - fz * ry, dy = fz * rx - fx * rz, dz = fx * ry - fy * rx;
        xf.setToTransform(rx, dx, fx, Ex, ry, dy, fy, Ey, rz, dz, fz, Ez);
    }

    /** Hauteur du sol ou des toits en (x, z) (null : pas de décor à éviter). */
    public java.util.function.DoubleBinaryOperator ground;
    /** Murs qui coupent une ligne de vue (murs de soutènement), ou null. */
    public interface Walls { boolean blocked(double x0, double y0, double z0, double x1, double y1, double z1); }
    public Walls walls;
    /** Tribune ou tunnel de ce côté de la piste près d'un échantillon (pas de caméra dedans), ou null. */
    public java.util.function.BiPredicate<Integer, Integer> stands;
    private final java.util.Map<Integer, double[]> tvSpots = new java.util.HashMap<>();

    /**
     * Emplacement d'une caméra TV près de l'échantillon i : côté préféré puis l'autre, à 6 puis 3 m derrière le
     * rail, hors des collines et des immeubles ; sinon au-dessus du bord de piste (comme sur un portique).
     */
    private double[] tvSpot(Track track, int i, int prefSide) {
        return tvSpots.computeIfAbsent(i * 2 + (prefSide > 0 ? 1 : 0), key -> {
            double ty = track.py[i];
            for (int[] tun : track.data.tunnels) {
                boolean in = tun[0] <= tun[1] ? i >= tun[0] && i <= tun[1] : i >= tun[0] || i <= tun[1];
                if (in) { // dans le tunnel : contre le mur, sous le plafond (6,2 m)
                    double lim = Math.max(1, (prefSide > 0 ? track.lr[i] : track.ll[i]) - 0.4);
                    return new double[]{track.px[i] - track.tz[i] * prefSide * lim, ty + 4.6, track.pz[i] + track.tx[i] * prefSide * lim};
                }
            }
            if (ground == null) {
                double lim = (prefSide > 0 ? track.lr[i] : track.ll[i]) + 6;
                return new double[]{track.px[i] - track.tz[i] * prefSide * lim, ty + 7, track.pz[i] + track.tx[i] * prefSide * lim};
            }
            // La portion filmée : la voiture arrive vers la caméra depuis ~200 m.
            int[] targets = new int[7];
            double s0 = track.s[i];
            double[] offs = {-200, -160, -120, -80, -45, -15, 5};
            for (int k = 0; k < offs.length; k++) targets[k] = sampleAt(track, s0 + offs[k]);
            double[] best = null;
            int bestScore = -1;
            for (double back : new double[]{0, 40, 80}) for (int side : new int[]{prefSide, -prefSide}) {
                int c = sampleAt(track, s0 - back); // plus en arrière si l'emplacement idéal est bouché
                if (stands != null && stands.test(c, side)) continue; // dans une tribune ou dans le tunnel
                for (double extra : new double[]{6, 3, 0.5}) {
                    double lim = (side > 0 ? track.lr[c] : track.ll[c]) + extra;
                    double x = track.px[c] - track.tz[c] * side * lim, z = track.pz[c] + track.tx[c] * side * lim;
                    double g = ground.applyAsDouble(x, z);
                    if (g > ty + 14) continue; // dans une colline ou un immeuble
                    // Dominer aussi le terrain alentour (talus, murs de soutènement juste à côté).
                    for (double[] o : new double[][]{{6, 0}, {-6, 0}, {0, 6}, {0, -6}}) g = Math.max(g, ground.applyAsDouble(x + o[0], z + o[1]));
                    for (double hgt : new double[]{9, 15, 24}) { // assez haut pour voir par-dessus murs et tribunes
                        double y = Math.max(ty + hgt, g + 2.5);
                        int score = 0;
                        for (int t : targets) if (visible(x, y, z, track.px[t], track.py[t] + 0.8, track.pz[t])) score++;
                        if (score > bestScore) { bestScore = score; best = new double[]{x, y, z}; }
                        if (score == targets.length) return best;
                    }
                }
            }
            if (bestScore >= 6) return best;
            // Rien de dégagé : vue plongeante au-dessus de la piste, en avant de la portion filmée.
            return new double[]{track.px[i], ty + 24, track.pz[i]};
        });
    }

    /** Ligne de vue dégagée (ni relief ni toit au-dessus du segment, avec 1,5 m de marge, tous les 2 m) ? */
    private boolean visible(double x0, double y0, double z0, double x1, double y1, double z1) {
        if (walls != null && walls.blocked(x0, y0, z0, x1, y1, z1)) return false;
        double len = Math.hypot(x1 - x0, z1 - z0);
        // Vue plongeante (8 % au moins), comme les caméras TV perchées : passe au-dessus des bosses non modélisées.
        if (y0 - y1 < Math.max(3, 0.08 * len)) return false;
        int steps = Math.max(2, (int) (len / 2));
        for (int k = 1; k < steps - 1; k++) {
            double t = k / (double) steps;
            double x = x0 + (x1 - x0) * t, y = y0 + (y1 - y0) * t, z = z0 + (z1 - z0) * t;
            if (ground.applyAsDouble(x, z) > y - 1.5) return false; // marge : le relief affiché est triangulé, la voiture a un volume
        }
        return true;
    }

    /** Caméra TV dont l'image est à l'écran (-1 : aucune encore). */
    private int tvCur = -1;

    private static boolean inTunnel(Track track, int i) {
        for (int[] tun : track.data.tunnels) if (tun[0] <= tun[1] ? i >= tun[0] && i <= tun[1] : i >= tun[0] || i <= tun[1]) return true;
        return false;
    }

    /** La caméra (posée près de l'échantillon cam) voit-elle la voiture ? Même côté du tunnel, relief et murs dégagés. */
    private boolean canSee(Track track, int cam, double[] eye, int carSeg, double x, double y, double z) {
        if (inTunnel(track, cam) != inTunnel(track, carSeg)) return false;
        if (ground == null) return true;
        if (walls != null && walls.blocked(eye[0], eye[1], eye[2], x, y, z)) return false;
        double len = Math.hypot(x - eye[0], z - eye[2]);
        int steps = Math.max(2, (int) (len / 2));
        for (int k = 1; k < steps - 1; k++) {
            double t = k / (double) steps;
            if (ground.applyAsDouble(eye[0] + (x - eye[0]) * t, eye[2] + (z - eye[2]) * t) > eye[1] + (y - eye[1]) * t - 0.5) return false;
        }
        return true;
    }

    /** Calcule d'avance l'emplacement de toutes les caméras TV (évite un à-coup au premier passage). */
    public void prepareTv(Track track) {
        double spacing = 220;
        for (int idx = 0; idx * spacing < track.length + spacing; idx++) {
            tvSpot(track, sampleAt(track, idx * spacing + spacing * 0.65), (idx % 2 == 0) ? 1 : -1);
        }
    }

    private static int sampleAt(Track t, double s) {
        s = ((s % t.length) + t.length) % t.length;
        int lo = 0, hi = t.n - 1;
        while (lo < hi) {
            int mid = (lo + hi + 1) >>> 1;
            if (t.s[mid] <= s) lo = mid; else hi = mid - 1;
        }
        return lo;
    }
}
