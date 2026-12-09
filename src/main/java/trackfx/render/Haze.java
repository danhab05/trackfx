package trackfx.render;

/**
 * Brume atmosphérique (perspective aérienne) : JavaFX n'a pas de brouillard, alors on la cuit dans les matériaux, par
 * tranches de distance à la piste (la caméra y est toujours). Couleur finale = éclairage x (1 - f) + brume x f.
 */
final class Haze {
    static final int BANDS = 8;
    /** Part de brume au loin (montagnes à plusieurs kilomètres). */
    static final double MAX = 0.62;

    private Haze() {}

    /** Tranche de brume d'un objet à {@code d} mètres de la piste. */
    static int band(double d) {
        double f = MAX * (1 - Math.exp(-Math.max(0, d - 140) / 1000));
        return (int) Math.round(f / MAX * (BANDS - 1));
    }

    static double fraction(int band) { return MAX * band / (BANDS - 1); }
}
