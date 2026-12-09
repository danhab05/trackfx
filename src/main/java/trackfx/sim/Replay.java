package trackfx.sim;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/**
 * Un replay est la suite des touches d'un tour : (pas, bits) à chaque changement. Comme la simulation est
 * déterministe, la rejouer reproduit le tour au millième près : c'est ce qui fait rouler le fantôme et le mode replay.
 * Encodage texte compatible avec le jeu web : "1." + base64 de varints LEB128 (écart de pas, touches).
 */
public final class Replay {
    private Replay() {}

    public record Event(int tick, int input) {}

    /** Enregistre les touches appliquées à chaque pas. */
    public static final class Recorder {
        public final List<Event> events = new ArrayList<>();
        private int last = -1;

        /** Touches appliquées au pas {@code tick} (0 = premier pas). */
        public void push(int tick, int input) {
            if (input != last) {
                events.add(new Event(tick, input));
                last = input;
            }
        }
    }

    /** Relit une suite d'événements pas à pas. */
    public static final class Player {
        private final List<Event> events;
        private int idx, current;

        public Player(List<Event> events) { this.events = events; }

        public int inputAt(int tick) {
            while (idx < events.size() && events.get(idx).tick <= tick) {
                current = events.get(idx).input;
                idx++;
            }
            return current;
        }
    }

    public static String encode(List<Event> events) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        int prev = 0;
        for (Event e : events) {
            varint(bytes, e.tick - prev);
            varint(bytes, e.input);
            prev = e.tick;
        }
        return "1." + Base64.getEncoder().encodeToString(bytes.toByteArray());
    }

    private static void varint(ByteArrayOutputStream out, long v) {
        do {
            int b = (int) (v & 0x7f);
            v >>>= 7;
            if (v > 0) b |= 0x80;
            out.write(b);
        } while (v > 0);
    }

    public static List<Event> decode(String text) {
        if (text == null || !text.startsWith("1.")) throw new IllegalArgumentException("format de replay inconnu");
        byte[] bin = Base64.getDecoder().decode(text.substring(2));
        List<Event> events = new ArrayList<>();
        int[] i = {0};
        int tick = 0;
        while (i[0] < bin.length) {
            tick += (int) readVarint(bin, i);
            events.add(new Event(tick, (int) readVarint(bin, i)));
        }
        return events;
    }

    private static long readVarint(byte[] bin, int[] i) {
        long v = 0, mul = 1;
        int b;
        do {
            if (i[0] >= bin.length) throw new IllegalArgumentException("replay tronqué");
            b = bin[i[0]++] & 0xff;
            v += (b & 0x7f) * mul;
            mul *= 128;
        } while ((b & 0x80) != 0);
        return v;
    }
}
