package trackfx.timing;

import java.util.List;

/** Fonctions de chronométrage : secteurs, couleurs façon TV, mise en forme des temps. */
public final class Timing {
    private Timing() {}

    public enum Color { PURPLE, GREEN, YELLOW, GREY }

    /** Les trois temps de secteur à partir des temps aux points de passage et du temps du tour. */
    public static int[] sectorTimes(List<Integer> splits, int[] sectorEnds, int time) {
        int a = splits.get(sectorEnds[0]), b = splits.get(sectorEnds[1]);
        return new int[]{a, b - a, time - b};
    }

    /** Couleur TV d'un temps : violet = meilleur absolu, vert = meilleur perso de la session, jaune = plus lent. */
    public static Color color(int time, Integer bestEver, Integer sessionBest, boolean deleted) {
        if (deleted) return Color.GREY;
        if (bestEver == null || time < bestEver) return Color.PURPLE;
        if (sessionBest == null || time < sessionBest) return Color.GREEN;
        return Color.YELLOW;
    }

    /** 1:09.954 ou 9.954 */
    public static String format(int ms) {
        if (ms < 0) return "--:--.---";
        int m = ms / 60000, s = (ms / 1000) % 60, r = ms % 1000;
        return m > 0 ? String.format("%d:%02d.%03d", m, s, r) : String.format("%d.%03d", s, r);
    }

    /** Toujours avec les minutes : 0:09.954 */
    public static String formatLong(int ms) {
        if (ms < 0) return "-:--.---";
        int m = ms / 60000, s = (ms / 1000) % 60, r = ms % 1000;
        return String.format("%d:%02d.%03d", m, s, r);
    }

    /** +0.234 / -1.020 */
    public static String formatDelta(double ms) {
        if (Double.isNaN(ms)) return "";
        long v = Math.round(ms);
        String sign = v < 0 ? "-" : "+";
        v = Math.abs(v);
        return v >= 60000 ? String.format("%s%d:%02d.%03d", sign, v / 60000, (v / 1000) % 60, v % 1000)
                : String.format("%s%d.%03d", sign, v / 1000, v % 1000);
    }
}
