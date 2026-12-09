package trackfx.sim;

/** Pilote automatique simple (tests, démonstration) : il ne produit que des touches, comme un joueur au clavier. */
public final class Autopilot {
    private final Track track;
    private final double[] targetSpeed;

    public Autopilot(Track track) { this(track, 0.8); }

    public Autopilot(Track track, double caution) {
        this.track = track;
        int n = track.n;
        double[] v = new double[n];
        double gripAero = track.setupGripAero != null ? track.setupGripAero : Car.GRIP_AERO;
        for (int i = 0; i < n; i++) {
            int a = (i - 5 + n) % n, c = (i + 5) % n;
            double ax = track.px[a], az = track.pz[a], bx = track.px[i], bz = track.pz[i], cx = track.px[c], cz = track.pz[c];
            double ab = Math.hypot(bx - ax, bz - az), bc = Math.hypot(cx - bx, cz - bz), ca = Math.hypot(ax - cx, az - cz);
            double cross = Math.abs((bx - ax) * (cz - az) - (bz - az) * (cx - ax));
            double r = (cross > 1e-9 ? (ab * bc * ca) / (2 * cross) : 1e9) + track.hw[i] * 0.6;
            double k = caution * r;
            double denom = 1 - gripAero * track.surfaceGrip * k;
            v[i] = denom <= 0.05 ? 90 : Math.min(90, Math.sqrt((Car.GRIP * track.surfaceGrip * k) / denom));
        }
        for (int pass = 0; pass < 2; pass++) {
            for (int k = n - 1; k >= 0; k--) {
                double nxt = v[(k + 1) % n];
                double decel = (Car.BRAKE + Car.BRAKE_AERO * nxt * nxt) * 0.7 * track.surfaceGrip;
                v[k] = Math.min(v[k], Math.sqrt(nxt * nxt + 2 * decel * track.segLen[k]));
            }
        }
        targetSpeed = v;
    }

    public int input(Car car) {
        Track t = track;
        double speed = car.forwardSpeed;
        double look = 5 + speed * 0.3;
        int i = car.pos.seg;
        double d = 0;
        while (d < look) { d += t.segLen[i]; i = t.next(i); }
        double dx = t.px[i] - car.x, dz = t.pz[i] - car.z;
        double lat = dx * -car.hz + dz * car.hx;
        double fwd = dx * car.hx + dz * car.hz;
        double desired = Math.atan2(lat, Math.max(fwd, 0.1));
        int bits = 0;
        double steerNow = car.steer * 0.35;
        if (desired > steerNow + 0.02) bits |= Car.INPUT_RIGHT;
        else if (desired < steerNow - 0.02) bits |= Car.INPUT_LEFT;
        double target = targetSpeed[t.next(t.next(car.pos.seg))];
        if (speed < target - 0.3) bits |= Car.INPUT_UP;
        else if (speed > target + 1.5) bits |= Car.INPUT_DOWN;
        return bits;
    }
}
