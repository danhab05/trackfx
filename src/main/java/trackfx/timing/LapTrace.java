package trackfx.timing;

import java.util.Arrays;

/**
 * Chrono du tour à chaque échantillon du circuit (une "trace"), d'où viennent l'écart en direct avec un tour de
 * référence et les mini-secteurs.
 */
public final class LapTrace {
    public final int n;
    /** times[i] : chrono quand la voiture a atteint l'échantillon i (-1 pas encore) ; times[n] = temps du tour. */
    public final int[] times;
    /** Prochain échantillon à atteindre. */
    public int next;

    public LapTrace(int n) {
        this.n = n;
        times = new int[n + 1];
        Arrays.fill(times, -1);
    }

    /** Appelé à chaque pas du tour chronométré. Seule la progression vers l'avant compte. */
    public void record(int seg, int elapsed) {
        if (next >= n) return;
        int ahead = seg - next;
        if (ahead < 0 || ahead > 300) return;
        for (int i = next; i <= seg; i++) times[i] = elapsed;
        next = seg + 1;
    }

    public void finish(int time) {
        for (int i = next; i < n; i++) times[i] = time;
        times[n] = time;
        next = n;
    }

    /** Chrono à une position (échantillon + fraction), interpolé ; NaN si inconnu. */
    public double timeAt(int seg, double u) {
        if (seg < 0 || seg >= n) return Double.NaN;
        double a = seg == 0 ? 0 : times[seg];
        int b = times[seg + 1];
        if (a < 0) return Double.NaN;
        return b < 0 ? a : a + (b - a) * u;
    }

    /** Écart en direct (ms, négatif = en avance) avec ce tour de référence. */
    public double liveDelta(int seg, double u, int elapsed) {
        double t = timeAt(seg, u);
        return Double.isNaN(t) ? Double.NaN : elapsed - t;
    }
}
