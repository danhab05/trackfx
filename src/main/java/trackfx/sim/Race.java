package trackfx.sim;

import java.util.ArrayList;
import java.util.List;

/**
 * Une tentative de tour chronométré : départ arrêté derrière la ligne (le chrono part à la première touche) ou départ
 * lancé (un élan depuis l'avant-dernier virage, le chrono part sur la ligne), points de passage dans l'ordre, arrivée
 * sur la ligne. Couper une chicane par son échappatoire, sortir des limites de piste (là où elles sont contrôlées) ou
 * entrer aux stands annule le tour, qui continue jusqu'à la ligne.
 */
public final class Race {
    public enum Phase { READY, OUTLAP, RUNNING, FINISHED }
    public enum StartMode { STANDING, FLYING }

    /** Code d'annulation pour les limites de piste. */
    public static final int INVALID_TRACK_LIMITS = -2;

    /** Départ lancé : l'élan commence à cette distance (m) avant le dernier virage... */
    private static final double RUNUP_BEFORE_LAST_CORNER = 250;
    /** ... à cette fraction de la vitesse de la trajectoire idéale. */
    private static final double RUNUP_SPEED = 0.8;

    /** Événements du tour (appelés pendant step()). */
    public interface Listener {
        default void onLapStart() {}
        default void onCheckpoint(int index, int time) {}
        default void onInvalid(int escapeOrCode) {}
        default void onFinish(int time) {}
    }

    public final Track track;
    public final StartMode start;
    /**
     * Tours bouclés sans s'arrêter avant le tour visé (relecture d'un tour enchaîné : on rejoue la séance depuis le
     * début, les tours précédents passent en silence).
     */
    public final int skip;
    /** Tours enchaînés : la ligne franchie, le tour suivant part aussitôt au lieu de finir la course. */
    public boolean chain;
    /** Tours bouclés depuis le départ (index du tour en cours). */
    public int lap;
    public Car car;
    public Phase phase = Phase.READY;
    /** Pas (ms) depuis la première touche : indexe le replay. */
    public int tick;
    /** Pas auquel le chrono du tour est parti (0 en départ arrêté). */
    public int lapStart;
    public int nextCheckpoint;
    /** Chrono du tour à chaque point de passage. */
    public final List<Integer> splits = new ArrayList<>();
    public int finishTime = -1;
    /** Tour annulé (échappatoire, limites, stands). */
    public boolean invalid;
    public Listener listener = new Listener() {};
    private int lastInput;
    private final Track.EscapeHit hit = new Track.EscapeHit();

    public Race(Track track, StartMode start) {
        this(track, start, 0);
    }

    public Race(Track track, StartMode start, int skip) {
        this.track = track;
        this.start = start;
        this.skip = skip;
        reset();
    }

    /** Copie exacte (instantané rejouable) ; l'écouteur n'est pas copié. */
    public Race copy() {
        Race r = new Race(track, start, skip);
        r.chain = chain;
        r.lap = lap;
        r.car = car.copy();
        r.phase = phase;
        r.tick = tick;
        r.lapStart = lapStart;
        r.nextCheckpoint = nextCheckpoint;
        r.splits.addAll(splits);
        r.finishTime = finishTime;
        r.invalid = invalid;
        r.lastInput = lastInput;
        return r;
    }

    /** Échantillon où commence l'élan d'un tour lancé : avant le dernier virage nommé. */
    public static int runupSample(Track track) {
        int last = -1;
        for (TrackFile.Corner c : track.data.corners) if (c.index > last && c.index < track.n - 30) last = c.index;
        if (last < 0) last = track.n - 1;
        return (int) ((last - Math.round(RUNUP_BEFORE_LAST_CORNER / (track.length / track.n)) + track.n) % track.n);
    }

    /** La voiture au début de l'élan : sur la trajectoire idéale, lancée (canonique : le tour se rejoue à partir des touches). */
    public static Car runupCar(Track track, boolean rolling) {
        int i = runupSample(track);
        RacingLine line = RacingLine.of(track);
        Car car = Car.create(track, i);
        double off = line.offset[i];
        car.x += -track.tz[i] * off;
        car.z += track.tx[i] * off;
        track.locate(car.x, car.z, i, car.pos);
        if (rolling) {
            double v = line.speed[i] * RUNUP_SPEED;
            car.vx = car.hx * v;
            car.vz = car.hz * v;
            car.speed = car.forwardSpeed = v;
        }
        return car;
    }

    public int gridSample() {
        return track.n - (int) Math.round(track.data.gridOffset / (track.length / track.n));
    }

    public void reset() {
        car = start == StartMode.FLYING ? runupCar(track, true) : Car.create(track, gridSample());
        phase = Phase.READY;
        tick = 0;
        lapStart = 0;
        nextCheckpoint = 0;
        splits.clear();
        finishTime = -1;
        invalid = false;
        lastInput = 0;
        lap = 0;
    }

    /** Avance d'un pas. Renvoie false quand la touche est ignorée (tour fini, ou en attente de la première touche). */
    public boolean step(int input) {
        if (phase == Phase.FINISHED) {
            // La voiture continue sur sa lancée après la ligne (visuel seulement).
            car.step(0, track);
            return false;
        }
        if (phase == Phase.READY) {
            if ((input & ~Car.INPUT_RESPAWN) == 0) return false;
            phase = start == StartMode.FLYING ? Phase.OUTLAP : Phase.RUNNING;
        }
        int pressed = input & ~lastInput;
        lastInput = input;
        tick++;
        if ((pressed & Car.INPUT_RESPAWN) != 0) {
            respawn();
            return true;
        }
        int prev = car.pos.seg;
        car.step(input, track);
        Track.Escape esc = car.escape >= 0 ? track.escapes.get(car.escape) : null;
        if (esc != null && !invalid && (esc.pit || TrackLimits.cuttingChicane(car, track))) {
            invalid = true;
            listener.onInvalid(car.escape);
        }
        if (!invalid && TrackLimits.beyondTrackLimits(car, track)) {
            int code = INVALID_TRACK_LIMITS;
            for (int k = 0; k < track.escapes.size(); k++) {
                Track.Escape e = track.escapes.get(k);
                if (e.pit && track.escapeDistance(e, car.x, car.z, hit).d < e.halfWidth + 1) code = k;
            }
            invalid = true;
            listener.onInvalid(code);
        }
        checkCrossings(prev, car.pos.seg);
        return true;
    }

    /** Chrono du tour en cours (ms ; 0 pendant l'élan d'un tour lancé). */
    public int elapsed() {
        return phase == Phase.OUTLAP || phase == Phase.READY ? 0 : tick - lapStart;
    }

    /** Remet la voiture, arrêtée, sur le dernier point de passage franchi (ou la grille, ou le début de l'élan). */
    private void respawn() {
        int[] cps = track.data.checkpoints;
        if (phase == Phase.OUTLAP) { car = runupCar(track, false); return; }
        car = Car.create(track, nextCheckpoint > 0 ? cps[nextCheckpoint - 1] : gridSample());
    }

    private boolean crossed(int prev, int moved, int target) {
        int d = track.delta(prev, target);
        return d > 0 && d <= moved;
    }

    private void checkCrossings(int prev, int cur) {
        int moved = track.delta(prev, cur);
        if (moved == 0 || moved > track.n / 2) return; // à l'arrêt ou en marche arrière
        int[] cps = track.data.checkpoints;
        if (phase == Phase.OUTLAP) {
            if (crossed(prev, moved, 0)) {
                phase = Phase.RUNNING;
                lapStart = tick;
                listener.onLapStart();
            }
            return;
        }
        if (nextCheckpoint < cps.length) {
            if (crossed(prev, moved, cps[nextCheckpoint])) {
                splits.add(elapsed());
                listener.onCheckpoint(nextCheckpoint, elapsed());
                nextCheckpoint++;
            }
        } else if (crossed(prev, moved, 0)) {
            int time = elapsed();
            if (lap < skip) { // tour d'avant le tour relu : on enchaîne en silence
                lap++;
                newLap();
                return;
            }
            finishTime = time;
            if (!chain) {
                phase = Phase.FINISHED;
                listener.onFinish(time);
                return;
            }
            listener.onFinish(time); // splits et invalid sont encore ceux du tour bouclé
            lap++;
            newLap();
            listener.onLapStart();
        }
    }

    private void newLap() {
        lapStart = tick;
        nextCheckpoint = 0;
        splits.clear();
        finishTime = -1;
        invalid = false;
    }
}
