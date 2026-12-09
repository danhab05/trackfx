package trackfx.tools;

import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintWriter;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Enregistreur de la télémétrie UDP officielle de F1 25 (Réglages > Télémétrie, port 20777, format 2025).
 * Sert à caler la physique de TrackFX sur des tours réels : vitesse, freinage, rapports, régime, trajectoire.
 *
 * <p>Pour chaque session du jeu, écrit dans {@code telemetry/} :
 * <ul>
 *   <li>{@code .csv} : la voiture du joueur à 60 Hz (position, vitesse, pédales, rapport, régime, tour...) ;</li>
 *   <li>{@code .bin} : les paquets bruts (mouvement, session, tours, télémétrie, état), pour les relire plus tard.
 *       Format : "F1TR" puis, par paquet, long nanos depuis le début, int longueur, octets (big-endian Java).</li>
 * </ul>
 * Lancer : {@code java -cp target/classes trackfx.tools.F1Telemetry [port]}. Ctrl+C pour arrêter.
 */
public final class F1Telemetry {
    private static final int HEADER = 29, CARS = 22;
    private static final int MOTION = 0, SESSION = 1, LAP = 2, TELEMETRY = 6, STATUS = 7;

    private long sessionUid = Long.MIN_VALUE;
    private final Map<Long, String> files = new HashMap<>();
    private PrintWriter csv;
    private DataOutputStream raw;
    private final long t0 = System.nanoTime();
    private int track = -1;
    private long lastLapMs = -1;
    // Dernier état connu de la voiture du joueur (mouvement et tour arrivent dans des paquets séparés).
    private float x, y, z, gLat, gLon, yaw, lapDist;
    private int lap, lapTimeMs, sector, pit, invalid;
    private int packets, lastSpeed, lastGear, lastRpm;
    private long lastPrint = System.nanoTime();
    private int format;

    public static void main(String[] args) throws IOException {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : 20777;
        new F1Telemetry().run(port);
    }

    private void run(int port) throws IOException {
        Files.createDirectories(Path.of("telemetry"));
        Runtime.getRuntime().addShutdownHook(new Thread(this::close));
        try (DatagramSocket socket = new DatagramSocket(null)) {
            socket.setReuseAddress(true);
            socket.bind(new InetSocketAddress(port));
            System.out.println("En écoute sur le port UDP " + port + ". Lance une session dans F1 25 (Ctrl+C pour arrêter).");
            byte[] buf = new byte[4096];
            DatagramPacket p = new DatagramPacket(buf, buf.length);
            while (true) {
                socket.receive(p);
                handle(buf, p.getLength());
            }
        }
    }

    private void handle(byte[] buf, int len) throws IOException {
        if (len < HEADER) return;
        ByteBuffer b = ByteBuffer.wrap(buf, 0, len).order(ByteOrder.LITTLE_ENDIAN);
        format = Short.toUnsignedInt(b.getShort(0));
        int id = Byte.toUnsignedInt(b.get(6));
        long uid = b.getLong(7);
        int player = Byte.toUnsignedInt(b.get(27));
        packets++;
        if (uid == 0) return; // menus / chargement : pas de session
        if (uid != sessionUid) newSession(uid);
        // Brut : seulement ce que le CSV ne garde pas (session, tours, état de la voiture), pour limiter la taille.
        if (id == SESSION || id == LAP || id == STATUS) {
            raw.writeLong(System.nanoTime() - t0);
            raw.writeInt(len);
            raw.write(buf, 0, len);
        }
        if (player >= CARS) return;
        switch (id) {
            case MOTION -> {
                int o = HEADER + player * 60;
                if (len < o + 60) return;
                x = b.getFloat(o); y = b.getFloat(o + 4); z = b.getFloat(o + 8);
                gLat = b.getFloat(o + 36); gLon = b.getFloat(o + 40);
                yaw = b.getFloat(o + 48);
            }
            case SESSION -> {
                int t = b.get(HEADER + 7);
                if (t != track) {
                    track = t;
                    System.out.println("Circuit : " + trackName(t) + " (id " + t + "), longueur "
                            + Short.toUnsignedInt(b.getShort(HEADER + 4)) + " m");
                }
            }
            case LAP -> {
                int stride = (len - HEADER - 2) / CARS;
                int o = HEADER + player * stride;
                if (stride < 38 || len < o + stride) return;
                long last = Integer.toUnsignedLong(b.getInt(o));
                lapTimeMs = b.getInt(o + 4);
                lapDist = b.getFloat(o + 20);
                lap = Byte.toUnsignedInt(b.get(o + 33));
                pit = Byte.toUnsignedInt(b.get(o + 34));
                sector = Byte.toUnsignedInt(b.get(o + 36)) + 1;
                invalid = Byte.toUnsignedInt(b.get(o + 37));
                if (lastLapMs < 0) {
                    lastLapMs = last;
                } else if (last > 0 && last != lastLapMs) {
                    System.out.println("Tour " + (lap - 1) + " : " + time(last));
                    lastLapMs = last;
                }
            }
            case TELEMETRY -> {
                int o = HEADER + player * 60;
                if (len < o + 60) return;
                int speed = Short.toUnsignedInt(b.getShort(o));
                float throttle = b.getFloat(o + 2), steer = b.getFloat(o + 6), brake = b.getFloat(o + 10);
                int gear = b.get(o + 15);
                int rpm = Short.toUnsignedInt(b.getShort(o + 16));
                int drs = b.get(o + 18);
                lastSpeed = speed; lastGear = gear; lastRpm = rpm;
                csv.printf(Locale.ROOT, "%.4f,%d,%.2f,%d,%d,%.3f,%.3f,%.3f,%d,%.3f,%.3f,%.3f,%d,%d,%d,%d,%d,%.3f,%.3f,%.4f%n",
                        b.getFloat(15), lap, lapDist, lapTimeMs, sector, x, y, z, speed, throttle, brake, steer,
                        gear, rpm, drs, pit, invalid, gLat, gLon, yaw);
            }
            default -> { }
        }
        long now = System.nanoTime();
        if (now - lastPrint > 2_000_000_000L) {
            System.out.printf(Locale.ROOT, "[format %d] %d paquets/s | tour %d, secteur %d, %d km/h, rapport %d, %d tr/min%n",
                    format, packets * 1_000_000_000L / (now - lastPrint), lap, sector, lastSpeed, lastGear, lastRpm);
            packets = 0;
            lastPrint = now;
            csv.flush();
            raw.flush();
        }
    }

    private void newSession(long uid) throws IOException {
        close();
        sessionUid = uid;
        track = -1;
        lastLapMs = -1;
        // Une session déjà vue (retour après un chargement) reprend son fichier au lieu de l'écraser.
        String name = files.computeIfAbsent(uid, u -> "telemetry/f1-"
                + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
                + "-" + Long.toHexString(u & 0xffffL));
        boolean fresh = !Files.exists(Path.of(name + ".csv"));
        csv = new PrintWriter(Files.newBufferedWriter(Path.of(name + ".csv"), StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND));
        if (fresh) csv.println("sessionTime,lap,lapDistance,lapTimeMs,sector,x,y,z,speedKmh,throttle,brake,steer,gear,rpm,drs,pitStatus,invalid,gLat,gLon,yaw");
        raw = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(name + ".bin", true), 1 << 16));
        if (fresh) raw.writeBytes("F1TR");
        System.out.println((fresh ? "Nouvelle session -> " : "Reprise de la session -> ") + name + ".csv");
    }

    private synchronized void close() {
        if (csv != null) csv.close();
        try {
            if (raw != null) raw.close();
        } catch (IOException ignored) {
        }
        csv = null;
        raw = null;
    }

    private static String time(long ms) {
        return String.format(Locale.ROOT, "%d:%06.3f", ms / 60000, (ms % 60000) / 1000.0);
    }

    static String trackName(int id) {
        return switch (id) {
            case 0 -> "Melbourne"; case 2 -> "Shanghai"; case 3 -> "Bahreïn"; case 4 -> "Barcelone";
            case 5 -> "Monaco"; case 6 -> "Montréal"; case 7 -> "Silverstone"; case 9 -> "Hungaroring";
            case 10 -> "Spa"; case 11 -> "Monza"; case 12 -> "Singapour"; case 13 -> "Suzuka";
            case 14 -> "Abou Dabi"; case 15 -> "Austin"; case 16 -> "Interlagos"; case 17 -> "Autriche";
            case 19 -> "Mexico"; case 20 -> "Bakou"; case 26 -> "Zandvoort"; case 27 -> "Imola";
            case 29 -> "Djeddah"; case 30 -> "Miami"; case 31 -> "Las Vegas"; case 32 -> "Losail";
            default -> "circuit " + id;
        };
    }
}
