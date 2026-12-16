package trackfx;

import java.util.List;

import trackfx.data.Circuit;
import trackfx.sim.Autopilot;
import trackfx.sim.Car;
import trackfx.sim.RacingLine;
import trackfx.sim.Race;
import trackfx.sim.Replay;
import trackfx.sim.Track;
import trackfx.timing.Timing;

/**
 * Vérification sans affichage : sur chaque circuit, le pilote automatique boucle un tour, puis le replay de ses touches
 * redonne exactement le même temps (déterminisme : c'est ce qui fait marcher le fantôme).
 * {@code java -cp ... trackfx.SimCheck [id...]}
 */
public final class SimCheck {
    public static void main(String[] args) {
        List<Circuit> list = args.length == 0 ? Circuit.ALL : java.util.Arrays.stream(args).map(Circuit::byId).toList();
        boolean ok = true;
        for (Circuit c : list) {
            long t0 = System.nanoTime();
            Track track = c.track();
            long t1 = System.nanoTime();
            RacingLine line = RacingLine.of(track);
            long t2 = System.nanoTime();
            System.out.printf("%-10s %5d échantillons, %.0f m, chargé en %d ms, trajectoire idéale %s (calculée en %d ms)%n",
                    c.id, track.n, track.length, (t1 - t0) / 1_000_000, Timing.format((int) Math.round(line.lapTime * 1000)), (t2 - t1) / 1_000_000);
            for (Race.StartMode mode : Race.StartMode.values()) {
                Race race = new Race(track, mode);
                Autopilot pilot = new Autopilot(track);
                Replay.Recorder rec = new Replay.Recorder();
                int[] invalid = {0};
                race.listener = new Race.Listener() {
                    @Override public void onInvalid(int code) { invalid[0]++; }
                };
                int guard = 0;
                while (race.phase != Race.Phase.FINISHED && guard++ < 400_000) {
                    int input = pilot.input(race.car);
                    if (race.step(input)) rec.push(race.tick - 1, input);
                }
                if (race.phase != Race.Phase.FINISHED) {
                    System.out.printf("   %-8s ÉCHEC : tour non terminé (échantillon %d, %.1f m/s)%n", mode, race.car.pos.seg, race.car.speed);
                    ok = false;
                    continue;
                }
                String code = Replay.encode(rec.events);
                Race again = new Race(track, mode);
                Replay.Player player = new Replay.Player(Replay.decode(code));
                while (again.phase != Race.Phase.FINISHED && again.tick < race.tick + 10) again.step(player.inputAt(again.tick));
                boolean same = again.finishTime == race.finishTime && again.car.x == race.car.x && again.car.z == race.car.z;
                ok &= same;
                System.out.printf("   %-8s tour %s (%s), %d points de passage, replay %d octets : %s%n", mode,
                        Timing.format(race.finishTime), race.invalid ? "annulé" : "valide", race.splits.size(), code.length(),
                        same ? "identique" : "DIFFÉRENT (" + Timing.format(again.finishTime) + ")");

                // Manette : les mêmes commandes codées en analogique à fond de course donnent exactement le même tour,
                // et le replay analogique se relit à l'identique.
                Race pad = new Race(track, mode);
                Autopilot pilot2 = new Autopilot(track);
                Replay.Recorder rec2 = new Replay.Recorder();
                guard = 0;
                while (pad.phase != Race.Phase.FINISHED && guard++ < 400_000) {
                    int b = pilot2.input(pad.car);
                    int steer = ((b & Car.INPUT_RIGHT) != 0 ? 127 : 0) - ((b & Car.INPUT_LEFT) != 0 ? 127 : 0);
                    int input = Car.analogInput(steer, (b & Car.INPUT_UP) != 0 ? 15 : 0, (b & Car.INPUT_DOWN) != 0 ? 15 : 0) | (b & Car.INPUT_RESPAWN);
                    if (pad.step(input)) rec2.push(pad.tick - 1, input);
                }
                Race padAgain = new Race(track, mode);
                Replay.Player player2 = new Replay.Player(Replay.decode(Replay.encode(rec2.events)));
                while (padAgain.phase != Race.Phase.FINISHED && padAgain.tick < pad.tick + 10) padAgain.step(player2.inputAt(padAgain.tick));
                boolean padSame = pad.finishTime == race.finishTime && pad.car.x == race.car.x && pad.car.z == race.car.z
                        && padAgain.finishTime == pad.finishTime && padAgain.car.x == pad.car.x;
                ok &= padSame;
                System.out.printf("   %-8s manette (analogique) : %s%n", mode,
                        padSame ? "même tour, replay identique" : "DIFFÉRENT (" + Timing.format(pad.finishTime) + " / " + Timing.format(padAgain.finishTime) + ")");
            }

            // Tours enchaînés (tour lancé) : chaque tour se rejoue à l'identique depuis le départ de la séance
            // (Race#skip), et depuis l'instantané pris sur la ligne (départ du fantôme).
            Race chain = new Race(track, Race.StartMode.FLYING);
            chain.chain = true;
            Autopilot pilot3 = new Autopilot(track);
            Replay.Recorder rec3 = new Replay.Recorder();
            List<Integer> times = new java.util.ArrayList<>();
            List<Race> starts = new java.util.ArrayList<>();
            Race[] holder = {chain};
            chain.listener = new Race.Listener() {
                @Override public void onLapStart() { Race r = holder[0].copy(); r.chain = false; starts.add(r); }
                @Override public void onFinish(int time) { times.add(time); }
            };
            int guard3 = 0;
            while (times.size() < 3 && guard3++ < 1_500_000) {
                int input = pilot3.input(chain.car);
                if (chain.step(input)) rec3.push(chain.tick - 1, input);
            }
            List<Replay.Event> ev3 = Replay.decode(Replay.encode(rec3.events));
            StringBuilder laps = new StringBuilder();
            boolean chainOk = times.size() == 3;
            for (int k = 0; k < times.size(); k++) {
                Race again = new Race(track, Race.StartMode.FLYING, k);
                Replay.Player pl = new Replay.Player(ev3);
                while (again.phase != Race.Phase.FINISHED && again.tick < 2_000_000) again.step(pl.inputAt(again.tick));
                Race snap = starts.get(k).copy();
                Replay.Player pl2 = new Replay.Player(ev3);
                while (snap.phase != Race.Phase.FINISHED && snap.tick < 2_000_000) snap.step(pl2.inputAt(snap.tick));
                boolean same = again.finishTime == times.get(k) && snap.finishTime == times.get(k);
                chainOk &= same;
                laps.append(Timing.format(times.get(k))).append(same ? "" : " (DIFFÉRENT : " + Timing.format(again.finishTime) + " / " + Timing.format(snap.finishTime) + ")").append("  ");
            }
            ok &= chainOk;
            System.out.printf("   enchaînés %s: %s%n", laps, chainOk ? "replays identiques" : "ÉCHEC");
        }
        System.out.println(ok ? "OK" : "ÉCHEC");
        if (!ok) System.exit(1);
    }

    private SimCheck() {}
}
