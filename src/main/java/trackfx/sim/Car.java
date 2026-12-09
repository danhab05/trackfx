package trackfx.sim;

import static trackfx.util.DMath.approach;
import static trackfx.util.DMath.clamp;
import static trackfx.util.DMath.rotateSmall;
import static trackfx.util.DMath.tanSmall;

/**
 * Monoplace arcade, avancée à pas fixe (1000 Hz). Déterministe : voir {@link trackfx.util.DMath}.
 * Accélération, freinage, direction, adhérence (avec appui aérodynamique), surfaces (herbe, gravier), pente,
 * collisions contre les rails et échappatoires.
 */
public final class Car {
    public static final int TICK_RATE = 1000;
    public static final double DT = 1.0 / TICK_RATE;

    public static final int INPUT_UP = 1, INPUT_DOWN = 2, INPUT_LEFT = 4, INPUT_RIGHT = 8;
    /** Retour au dernier point de passage, à l'arrêt (le chrono continue). */
    public static final int INPUT_RESPAWN = 16;
    /**
     * Manette : volant et pédales dosés, codés dans les bits de commande (donc dans les replays).
     * Bits 8-15 : volant, entier signé -127..127 ; bits 16-19 : accélérateur 0..15 ; bits 20-23 : frein 0..15.
     * Sans ce bit, les commandes restent tout-ou-rien (clavier, jeu web) : calcul identique au bit près.
     */
    public static final int INPUT_ANALOG = 32;

    /** Commande manette (0 si tout est au neutre, pour ne pas lancer le chrono). */
    public static int analogInput(int steer, int throttle, int brake) {
        steer = Math.max(-127, Math.min(127, steer));
        throttle = Math.max(0, Math.min(15, throttle));
        brake = Math.max(0, Math.min(15, brake));
        if (steer == 0 && throttle == 0 && brake == 0) return 0;
        return INPUT_ANALOG | (steer & 0xff) << 8 | throttle << 16 | brake << 20;
    }

    /** Accélérateur dosé de la commande (0..1). */
    public static double throttleOf(int input) {
        return (input & INPUT_ANALOG) != 0 ? ((input >> 16) & 15) / 15.0 : (input & INPUT_UP) != 0 ? 1 : 0;
    }

    /** Frein dosé de la commande (0..1). */
    public static double brakeOf(int input) {
        return (input & INPUT_ANALOG) != 0 ? ((input >> 20) & 15) / 15.0 : (input & INPUT_DOWN) != 0 ? 1 : 0;
    }

    // ------------------------------------------------------------------ constantes du modèle
    public static final double WHEELBASE = 3.6, HALF_WIDTH = 0.95, HALF_LENGTH = 2.75;
    /** Braquage à l'arrêt (rad), réduit avec la vitesse. */
    public static final double MAX_STEER = 0.5, STEER_SPEED_FALLOFF = 28;
    public static final double STEER_RATE = 6.5, STEER_RETURN_RATE = 9, STEER_COUNTER_RATE = 13;
    /** Adhérence latérale : base + aéro * v^2 (m/s^2), calée sur les qualifications de Monaco 2025. */
    public static final double GRIP = 28, GRIP_AERO = 0.0065;
    /** Rotation permise au-delà de la limite d'adhérence (l'arrière peut décrocher un peu). */
    public static final double YAW_OVERSHOOT = 1.12;
    /** Vitesse à laquelle les pneus annulent la glisse latérale (1/s). */
    public static final double LATERAL_STIFFNESS = 30;
    public static final double TRACTION = 13;
    /** Puissance massique (W/kg). */
    public static final double POWER = 1000;
    public static final double DRAG = 0.0014, ROLLING = 0.6, ENGINE_BRAKE = 1.6;
    /** Freinage : ~4.8 g à 290 km/h, ~2.2 g à basse vitesse. */
    public static final double BRAKE = 15, BRAKE_AERO = 0.0036;
    public static final double REVERSE_ACCEL = 7, REVERSE_MAX = 12;
    public static final double GRAVITY = 9.81, WALL_RESTITUTION = 0.15;
    public static final double GRASS_GRIP = 0.6, GRASS_DRAG = 2.5, GRASS_DRAG_V = 0.02;
    public static final double GRAVEL_GRIP = 0.45, GRAVEL_DRAG = 4, GRAVEL_DRAG_V = 0.15;

    // ------------------------------------------------------------------ état
    public double x, z, y;
    /** Cap unitaire (avant de la voiture) dans le plan xz. */
    public double hx, hz;
    public double vx, vz;
    public double steer;
    public final Track.Pos pos = new Track.Pos();
    /** Sorties pour les effets, recalculées à chaque pas. */
    public double slip, wallHit;
    /** Échappatoire (ou voie des stands) sous la voiture, hors du couloir du circuit, ou -1. */
    public int escape = -1;
    /** Surface sous la voiture (Track.SURFACE_*). */
    public int surface;
    public double speed, forwardSpeed;
    public boolean throttle, braking;

    private final double[] rot = new double[2];
    private final Track.EscapeHit hit = new Track.EscapeHit();
    private final Track.Pos bodyPos = new Track.Pos();

    /** Points du contour de la caisse (repère voiture : avant, droite), 1.1 m d'écart sur les flancs. */
    private static final double[][] BODY;
    static {
        BODY = new double[3 + 12][];
        BODY[0] = new double[]{0, 0};
        BODY[1] = new double[]{HALF_LENGTH, 0};
        BODY[2] = new double[]{-HALF_LENGTH, 0};
        int k = 3;
        for (int i = 0; i < 6; i++) {
            double a = -HALF_LENGTH + (2 * HALF_LENGTH * i) / 5;
            BODY[k++] = new double[]{a, HALF_WIDTH};
            BODY[k++] = new double[]{a, -HALF_WIDTH};
        }
    }

    /** Voiture arrêtée sur l'échantillon donné, dans l'axe. */
    public static Car create(Track track, int sampleIndex) {
        int i = ((sampleIndex % track.n) + track.n) % track.n;
        Car c = new Car();
        c.x = track.px[i];
        c.z = track.pz[i];
        c.y = track.py[i];
        c.hx = track.tx[i];
        c.hz = track.tz[i];
        track.locate(c.x, c.z, i, c.pos);
        return c;
    }

    public Car copy() {
        Car c = new Car();
        c.x = x; c.z = z; c.y = y; c.hx = hx; c.hz = hz; c.vx = vx; c.vz = vz; c.steer = steer;
        c.pos.copyFrom(pos);
        c.slip = slip; c.wallHit = wallHit; c.escape = escape; c.surface = surface; c.speed = speed;
        c.forwardSpeed = forwardSpeed; c.throttle = throttle; c.braking = braking;
        return c;
    }

    /** Sort la voiture d'un rail (n pointe vers le rail) et applique le choc ; (ax, az) est la direction du rail. */
    private void collide(double nx, double nz, double push, double ax, double az) {
        x -= nx * push;
        z -= nz * push;
        double vn = vx * nx + vz * nz;
        if (vn <= 0) return;
        wallHit = vn;
        vx -= nx * vn * (1 + WALL_RESTITUTION);
        vz -= nz * vn * (1 + WALL_RESTITUTION);
        // Perte de vitesse et voiture remise le long du rail.
        double keep = 1 - Math.min(0.45, vn * 0.025);
        vx *= keep;
        vz *= keep;
        double f = Math.min(0.6, vn * 0.05);
        double nhx = hx + (ax - hx) * f;
        double nhz = hz + (az - hz) * f;
        double inv = 1 / Math.sqrt(nhx * nhx + nhz * nhz);
        hx = nhx * inv;
        hz = nhz * inv;
    }

    /**
     * Toute la voiture est sur un sol ouvert : chaque point de la caisse est dans le couloir du circuit ou sur une
     * échappatoire, et là où il dépasse un rail, ce rail est ouvert (pas de mur invisible à l'entrée des échappatoires).
     */
    private boolean bodyOnOpenGround(Track track, int seg) {
        if (track.escapes.isEmpty()) return false;
        double rx = -hz, rz = hx;
        for (double[] b : BODY) {
            double bx = x + hx * b[0] + rx * b[1], bz = z + hz * b[0] + rz * b[1];
            Track.Pos q = track.locate(bx, bz, seg, bodyPos);
            double lim = q.lateral > 0 ? q.right : q.left, lat = q.lateral > 0 ? q.lateral : -q.lateral;
            if (lat <= lim) continue;
            if (!track.onEscape(bx, bz, false)) return false;
            double sgn = q.lateral > 0 ? lim : -lim;
            int j = track.next(q.seg);
            double wx = track.px[q.seg] + (track.px[j] - track.px[q.seg]) * q.u - track.tz[q.seg] * sgn;
            double wz = track.pz[q.seg] + (track.pz[j] - track.pz[q.seg]) * q.u + track.tx[q.seg] * sgn;
            if (!track.onEscape(wx, wz, false)) return false;
        }
        return true;
    }

    /** Avance la voiture d'un pas (1 ms) avec les touches données (bits INPUT_*). */
    public void step(int input, Track track) {
        boolean left = (input & INPUT_LEFT) != 0;
        boolean right = (input & INPUT_RIGHT) != 0;
        boolean up = (input & INPUT_UP) != 0;
        boolean down = (input & INPUT_DOWN) != 0;
        // Pédales dosées (manette) : 1 au clavier, donc multiplications exactes et calcul inchangé.
        double gas = 1, brk = 1;
        double target;
        if ((input & INPUT_ANALOG) != 0) {
            target = (byte) (input >> 8) / 127.0;
            gas = ((input >> 16) & 15) / 15.0;
            brk = ((input >> 20) & 15) / 15.0;
            up = gas > 0;
            down = brk > 0;
        } else {
            target = (right ? 1 : 0) - (left ? 1 : 0);
        }

        // Volant.
        double rate = STEER_RATE;
        if (target == 0) rate = STEER_RETURN_RATE;
        else if (target * steer < 0) rate = STEER_COUNTER_RATE;
        steer = approach(steer, target, rate * DT);

        double fwd = vx * hx + vz * hz;
        double spd = Math.sqrt(vx * vx + vz * vz);
        int sf = surface;
        double gripK = sf == Track.SURFACE_GRASS ? GRASS_GRIP : sf == Track.SURFACE_GRAVEL ? GRAVEL_GRIP : 1;
        double gripAero = track.setupGripAero != null ? track.setupGripAero : GRIP_AERO;
        double drag = track.setupDrag != null ? track.setupDrag : DRAG;
        double grip = (GRIP + gripAero * spd * spd) * gripK * track.surfaceGrip;

        // Lacet : bicyclette cinématique, plafonnée par ce que les pneus tiennent.
        double absFwd = fwd < 0 ? -fwd : fwd;
        double steerAngle = (steer * MAX_STEER) / (1 + absFwd / STEER_SPEED_FALLOFF);
        double yawRate = (fwd * tanSmall(steerAngle)) / WHEELBASE;
        if (spd > 1) {
            double maxYaw = (grip * YAW_OVERSHOOT) / spd;
            yawRate = clamp(yawRate, -maxYaw, maxYaw);
        }
        rotateSmall(hx, hz, yawRate * DT, rot);
        hx = rot[0];
        hz = rot[1];

        // Vitesse dans le (nouveau) repère de la voiture.
        double rx = -hz, rz = hx;
        fwd = vx * hx + vz * hz;
        double lat = vx * rx + vz * rz;

        // Efforts longitudinaux.
        double along = 0;
        int moving = fwd > 0.5 ? 1 : fwd < -0.5 ? -1 : 0;
        // Limiteur des stands.
        boolean limited = escape >= 0 && track.escapes.get(escape).pit && fwd >= track.pitLimit;
        if (up) {
            if (moving < 0) along += BRAKE * gas;
            else if (!limited) along += Math.min(TRACTION * gripK * track.surfaceGrip, POWER / (fwd > 1 ? fwd : 1)) * gas;
        }
        if (down) {
            if (moving > 0) along -= (BRAKE + BRAKE_AERO * spd * spd) * track.surfaceGrip * brk;
            else if (fwd > -REVERSE_MAX) along -= REVERSE_ACCEL * brk;
        }
        along -= drag * fwd * absFwd;
        // Gravité le long de la pente.
        int i = pos.seg;
        along -= GRAVITY * track.slope(i) * (hx * track.tx[i] + hz * track.tz[i]);

        double resist = ROLLING + (up || down ? 0 : ENGINE_BRAKE);
        if (sf == Track.SURFACE_GRASS) resist += GRASS_DRAG + GRASS_DRAG_V * absFwd;
        else if (sf == Track.SURFACE_GRAVEL) resist += GRAVEL_DRAG + GRAVEL_DRAG_V * absFwd;
        if (fwd > 0) fwd = Math.max(0, fwd + along * DT - resist * DT);
        else if (fwd < 0) fwd = Math.min(0, fwd + along * DT + resist * DT);
        else fwd += along * DT;
        if (!up && !down && fwd > -0.05 && fwd < 0.05) fwd = 0;

        // L'adhérence latérale ramène la vitesse dans l'axe de la voiture, jusqu'à la limite.
        double latAcc = clamp(-lat * LATERAL_STIFFNESS, -grip, grip) * DT;
        slip = lat < 0 ? -lat : lat;
        lat = Math.abs(latAcc) >= Math.abs(lat) ? 0 : lat + latAcc;

        vx = hx * fwd + rx * lat;
        vz = hz * fwd + rz * lat;
        x += vx * DT;
        z += vz * DT;

        // Position sur le circuit et rails.
        Track.Pos p = track.locate(x, z, pos.seg, pos);
        int ti = p.seg;
        double ttx = track.tx[ti], ttz = track.tz[ti];
        double along2 = hx * ttx + hz * ttz;
        double across = hx * ttz - hz * ttx;
        double margin = HALF_WIDTH * Math.abs(along2) + HALF_LENGTH * Math.abs(across);
        double limitRight = p.right - margin;
        double limitLeft = p.left - margin;
        wallHit = 0;
        escape = -1;
        double escY = 0;
        if (p.lateral > limitRight || p.lateral < -limitLeft) {
            int side = p.lateral > 0 ? 1 : -1;
            double limit = side > 0 ? limitRight : limitLeft;
            double trackPush = (side > 0 ? p.lateral : -p.lateral) - limit;
            // Hors du couloir du circuit : la voiture est peut-être sur une échappatoire.
            double escPush = Double.POSITIVE_INFINITY, enx = 0, enz = 0;
            for (int k = 0; k < track.escapes.size(); k++) {
                Track.Escape e = track.escapes.get(k);
                track.escapeDistance(e, x, z, hit);
                double lim = e.halfWidth - HALF_WIDTH;
                if (hit.d <= lim) { escape = k; escY = hit.y; escPush = 0; break; }
                if (hit.d - lim < escPush) { escPush = hit.d - lim; enx = hit.nx; enz = hit.nz; }
            }
            if (escPush > 0 && bodyOnOpenGround(track, p.seg)) {
                escPush = 0;
                for (int k = 0; k < track.escapes.size(); k++) {
                    Track.Escape e = track.escapes.get(k);
                    if (!e.pit && track.escapeDistance(e, x, z, hit).d < e.halfWidth + Track.ESCAPE_OPEN_MARGIN) {
                        escape = k;
                        escY = hit.y;
                        break;
                    }
                }
            }
            if (escPush > 0) {
                if (escPush < trackPush) {
                    // Le bord le plus proche est celui d'une échappatoire : on glisse le long.
                    int dir = hx * -enz + hz * enx >= 0 ? 1 : -1;
                    collide(enx, enz, escPush, -enz * dir, enx * dir);
                } else {
                    int dir = along2 >= 0 ? 1 : -1;
                    collide(-ttz * side, ttx * side, trackPush, ttx * dir, ttz * dir);
                }
                track.locate(x, z, p.seg, pos);
            }
        }

        y = escape >= 0 ? escY : pos.y;
        surface = escape >= 0 || !track.permanent ? 0 : track.surfaceAt(pos.seg, pos.lateral);
        speed = Math.sqrt(vx * vx + vz * vz);
        forwardSpeed = vx * hx + vz * hz;
        throttle = up;
        braking = down && forwardSpeed > 0.5;
    }
}
