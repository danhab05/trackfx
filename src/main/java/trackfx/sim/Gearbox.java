package trackfx.sim;

/**
 * Boîte de vitesses F1 2025 pour le HUD et le son (visuel seulement, hors simulation). Huit rapports ; vitesse
 * maximale de chaque rapport au passage à ~12 000 tr/min.
 */
public final class Gearbox {
    private Gearbox() {}

    /** m/s à SHIFT_RPM pour chaque rapport. */
    public static final double[] GEAR_TOP = {28, 37.5, 46, 54, 62.5, 71, 79, 92};
    public static final double SHIFT_RPM = 12000, IDLE_RPM = 4000, MIN_RPM = 5500;

    /** Rapport engagé (0 = point mort, -1 = marche arrière). */
    public static int gear(double forwardSpeed) {
        if (forwardSpeed < -0.5) return -1;
        if (forwardSpeed < 0.5) return 0;
        int g = 0;
        while (g < GEAR_TOP.length - 1 && forwardSpeed > GEAR_TOP[g] * 0.985) g++;
        return g + 1;
    }

    /** Régime moteur (tr/min). */
    public static double rpm(double forwardSpeed) {
        double v = Math.abs(forwardSpeed);
        if (v < 0.5) return IDLE_RPM;
        int g = Math.max(1, gear(v));
        return Math.max(MIN_RPM, (SHIFT_RPM * v) / GEAR_TOP[g - 1]);
    }
}
