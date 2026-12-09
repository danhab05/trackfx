package trackfx.sim;

/**
 * Limites de piste et chicanes coupées, comme en F1 : une voiture a quitté la piste quand ses quatre pneus sont
 * entièrement au-delà du bord (ligne blanche sur un circuit permanent, bord de la chaussée en ville).
 */
public final class TrackLimits {
    private TrackLimits() {}

    /** La ligne blanche du bord est peinte de 0.7 m à 0.45 m à l'intérieur du bord de la chaussée. */
    public static final double WHITE_LINE_OUTER = 0.45, WHITE_LINE_INNER = 0.7;
    private static final double AXLE = Car.WHEELBASE / 2, WHEEL_Y = 0.8;
    private static final double FRONT_HALF = 0.15, REAR_HALF = 0.2, PATCH_HALF_LENGTH = 0.1;

    /** Bord de la piste (m depuis l'axe) à l'échantillon i. */
    public static double trackEdge(Track track, int i) {
        return track.permanent ? track.hw[i] - WHITE_LINE_OUTER : track.hw[i];
    }

    private static final ThreadLocal<Track.Pos> WP = ThreadLocal.withInitial(Track.Pos::new);

    /** Nombre de pneus entièrement au-delà du bord, du même côté. */
    public static int wheelsOff(Car car, Track track) {
        Track.Pos p = car.pos;
        double lat = p.lateral < 0 ? -p.lateral : p.lateral;
        if (lat < trackEdge(track, p.seg) - 2) return 0;
        double rx = -car.hz, rz = car.hx;
        int left = 0, right = 0;
        Track.Pos wp = WP.get();
        for (int w = 0; w < 4; w++) {
            double a = w < 2 ? AXLE : -AXLE, s = (w & 1) == 0 ? WHEEL_Y : -WHEEL_Y;
            Track.Pos q = track.locate(car.x + car.hx * a + rx * s, car.z + car.hz * a + rz * s, p.seg, wp);
            int i = q.seg;
            double along = car.hx * track.tx[i] + car.hz * track.tz[i], across = car.hx * track.tz[i] - car.hz * track.tx[i];
            double ext = (w < 2 ? FRONT_HALF : REAR_HALF) * (along < 0 ? -along : along) + PATCH_HALF_LENGTH * (across < 0 ? -across : across);
            double edge = trackEdge(track, i);
            if (q.lateral - ext > edge) right++;
            else if (q.lateral + ext < -edge) left++;
        }
        return Math.max(left, right);
    }

    public static boolean allWheelsOff(Car car, Track track) { return wheelsOff(car, track) == 4; }

    /** La voiture coupe une chicane : sur son échappatoire, les quatre roues hors de la piste. */
    public static boolean cuttingChicane(Car car, Track track) {
        return car.escape >= 0 && track.escapes.get(car.escape).cut && allWheelsOff(car, track);
    }

    /** Limites de piste : quatre roues dehors, sur un circuit où elles sont contrôlées. */
    public static boolean beyondTrackLimits(Car car, Track track) {
        return track.trackLimits && allWheelsOff(car, track);
    }
}
