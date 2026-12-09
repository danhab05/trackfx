package trackfx.util;

/**
 * Mathématiques déterministes de la simulation.
 * <p>IEEE-754 (et Java depuis la version 17, toujours "strictfp") garantit des résultats identiques au bit près pour
 * + - * / et sqrt, mais pas pour sin, cos, exp, pow ou atan2. La simulation n'utilise que ces fonctions (plus
 * abs, min, max, floor, sqrt) : rejouer les mêmes touches redonne exactement le même tour, ce qui fait marcher le
 * fantôme et le replay.</p>
 */
public final class DMath {
    private DMath() {}

    public static double clamp(double v, double lo, double hi) { return v < lo ? lo : v > hi ? hi : v; }

    /** tan(x) pour |x| <= ~0.7 (série de Taylor, erreur < 0.1 %). */
    public static double tanSmall(double x) {
        double x2 = x * x;
        return x * (1 + x2 * (1.0 / 3 + x2 * (2.0 / 15 + x2 * (17.0 / 315))));
    }

    /** Tourne le vecteur unitaire (x, z) d'un petit angle a et le renormalise ; résultat dans out[0], out[1]. */
    public static void rotateSmall(double x, double z, double a, double[] out) {
        double a2 = a * a;
        double c = 1 - a2 * (0.5 - a2 / 24);
        double s = a * (1 - a2 * (1.0 / 6 - a2 / 120));
        double nx = x * c - z * s;
        double nz = x * s + z * c;
        double inv = 1 / Math.sqrt(nx * nx + nz * nz);
        out[0] = nx * inv;
        out[1] = nz * inv;
    }

    /** Rapproche v de target d'au plus maxDelta. */
    public static double approach(double v, double target, double maxDelta) {
        return v < target ? Math.min(v + maxDelta, target) : Math.max(v - maxDelta, target);
    }

    /** atan(x) déterministe (réduction de demi-angle puis série impaire courte). */
    public static double atanSmall(double x) {
        if (x < 0) return -atanSmall(-x);
        if (x > 1) return Math.PI / 2 - atanSmall(1 / x);
        double h = x / (1 + Math.sqrt(1 + x * x)), h2 = h * h;
        return 2 * h * (1 - h2 * (1.0 / 3 - h2 * (1.0 / 5 - h2 * (1.0 / 7 - h2 / 9))));
    }
}
