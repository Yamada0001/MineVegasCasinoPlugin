package com.minevegascasino.plugin.verification;

import com.minevegascasino.plugin.games.arcade.core.ArcadeGame;
import com.minevegascasino.plugin.machine.ArcadeModelCatalog;
import com.minevegascasino.plugin.machine.ArcadeVisualFrame;
import com.minevegascasino.plugin.machine.ArcadeVisuals;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Serverless checks for the same public-frame sampler used by the live animation scheduler. */
public final class RoyaleMotionChecks {
    private static final List<String> KINDS = List.of("sicbo", "mines", "scratch", "pressdice", "memory", "voyage");
    private static int checks;

    public static void main(String[] args) throws Exception {
        Path root = args.length == 0 ? Path.of(".") : Path.of(args[0]);
        try (var input = Files.newInputStream(root.resolve("src/main/resources/arcade-models.json"))) {
            var catalog = ArcadeModelCatalog.read(input);
            dice(catalog);
            boards(catalog);
            voyage(catalog);
            visibility(catalog);
        }
        System.out.println("RoyaleMotionChecks: " + checks + " deterministic motion and public-frame checks passed");
    }

    private static void dice(ArcadeModelCatalog catalog) {
        var closed = snap(1, false, List.of(), List.of(0), Map.of());
        var result = snap(2, true, List.of(cell(0, "2"), cell(1, "5"), cell(2, "3")), List.of(10), Map.of());
        var start = sample(catalog, "sicbo", closed, result, 0);
        var mid = sample(catalog, "sicbo", closed, result, .5);
        var end = sample(catalog, "sicbo", closed, result, 1);
        check(start.terminal(), "Sic Bo did not publish the terminal flag immediately");
        check(p(start, 3).position().x() < p(mid, 3).position().x() && p(mid, 3).position().x() < p(end, 3).position().x(), "Cup did not sweep toward the dock");
        check(p(mid, 3).position().y() > p(end, 3).position().y() + 4, "Cup did not lift above its dock");
        check(p(mid, 0).position().y() > p(end, 0).position().y() && p(mid, 0).yaw() != p(mid, 1).yaw(), "Sic Bo dice did not independently settle");
        timeline(catalog, "sicbo", closed, result);
        timeline(catalog, "sicbo", null, result);

        var once = snap(3, false, List.of(cell(0, "5")), List.of(0, 0), Map.of("lastRollSeat", 0L, "rolls", 1L, "turnScore", 5L));
        var twice = snap(4, false, List.of(cell(0, "5")), List.of(0, 0), Map.of("lastRollSeat", 0L, "rolls", 2L, "turnScore", 10L));
        var bank = snap(5, false, List.of(cell(0, "5")), List.of(10, 0), Map.of("lastRollSeat", 0L, "rolls", 0L));
        var autoBank = snap(5, true, List.of(cell(0, "5")), List.of(15, 0), Map.of("lastRollSeat", 0L, "rolls", 0L));
        var rollMid = p(sample(catalog, "pressdice", once, twice, .5), 0);
        var dieRest = p(ArcadeVisuals.project(catalog, "pressdice", bank, false), 0);
        check(Math.abs(rollMid.yaw()) > 180 && rollMid.position().y() > dieRest.position().y() + 2, "Repeated Press Dice point did not roll");
        check(p(sample(catalog, "pressdice", twice, bank, .5), 0).equals(dieRest), "Bank fabricated another roll");
        check(p(sample(catalog, "pressdice", twice, autoBank, .5), 0).yaw() != dieRest.yaw(), "A roll ending in auto-bank did not animate");
        timeline(catalog, "pressdice", once, twice);
        timeline(catalog, "pressdice", twice, autoBank);
    }

    private static void boards(ArcadeModelCatalog catalog) {
        for (String kind : List.of("mines", "scratch", "memory")) {
            var covered = new ArrayList<ArcadeGame.Cell>();
            for (int i = 0; i < 16; i++) covered.add(new ArcadeGame.Cell(i, "?", false, false));
            var shown = new ArrayList<>(covered);
            shown.set(0, cell(0, switch (kind) { case "mines" -> "SAFE"; case "scratch" -> "PRIZE_5"; default -> "PAIR_0"; }));
            var a = snap(1, false, covered, List.of(0), Map.of());
            var b = snap(2, false, shown, List.of(0), Map.of());
            var mid = sample(catalog, kind, a, b, .5);
            var end = sample(catalog, kind, a, b, 1);
            check(p(mid, 0).position().y() > p(end, 0).position().y(), "Changed cell did not lift: " + kind);
            check(p(mid, 1).equals(p(end, 1)), "Unchanged neighboring cell moved: " + kind);
            if (kind.equals("scratch")) {
                var scrape = p(sample(catalog, kind, a, b, .25), 0);
                check(scrape.position().x() != p(end, 0).position().x() && scrape.scale() < p(end, 0).scale(), "Scratch did not sweep and sharpen");
            }
            if (kind.equals("memory")) {
                check(Math.abs(p(mid, 0).yaw()) > 70 && p(mid, 0).scale() < p(end, 0).scale() * .3, "Memory did not suggest a flip");
                timeline(catalog, kind, b, snap(3, false, covered, List.of(0), Map.of()));
            }
            timeline(catalog, kind, a, b);
            timeline(catalog, kind, a, snap(3, true, shown, List.of(0), Map.of()));
        }
    }

    private static void voyage(ArcadeModelCatalog catalog) {
        var a = snap(1, false, List.of(), List.of(1, 0), Map.of("length", 8L, "seat0Progress", 1L));
        var b = snap(2, false, List.of(), List.of(3, 0), Map.of("length", 8L, "seat0Progress", 4L,
            "seat0Treasure", 3L, "seat0LastAction", (long)ArcadeGame.Action.RISK.ordinal(), "seat0LastDie", 1L));
        var start = sample(catalog, "voyage", a, b, 0);
        var mid = sample(catalog, "voyage", a, b, .5);
        var end = sample(catalog, "voyage", a, b, 1);
        var ship = p(mid, 16).position();
        check(p(start, 16).equals(p(ArcadeVisuals.project(catalog, "voyage", a, false), 16)), "Ship teleported before setting sail");
        check(ship.y() > p(end, 16).position().y() && !ship.equals(p(start, 16).position()), "Ship did not travel and bob");
        for (int marker : new int[] {20, 21}) {
            var mark = p(mid, marker);
            check(mark.position().x() == ship.x() && mark.position().z() == ship.z() && mark.yaw() != 0,
                "Marker did not move with its public ship");
        }
        check(p(mid, 0).equals(p(end, 0)) && p(mid, 18).scale() == ArcadeVisuals.HIDDEN, "Voyage moved an unchanged node or showed an unoccupied ship");
        var choice = snap(3, false, b.cells(), b.scores(), b.numbers());
        check(sample(catalog, "voyage", b, choice, .5).equals(ArcadeVisuals.project(catalog, "voyage", choice, false)), "Pending choice invented a movement");
        var nextStorm = new ArcadeGame.Snapshot(3, b.turn() + 1, 0, 2, false, b.scores(), b.cells(), Set.of(), b.numbers(), Set.of());
        var replay = sample(catalog, "voyage", b, nextStorm, .5);
        check(p(replay, 20).yaw() != 0 && p(replay, 16).equals(p(end, 16)), "A repeated public storm did not pulse or moved the stationary ship");
        timeline(catalog, "voyage", a, b);
        timeline(catalog, "voyage", b, a);
    }

    private static void visibility(ArcadeModelCatalog catalog) {
        var initial = snap(1, false, List.of(), List.of(0), Map.of());
        for (String kind : KINDS) {
            String secret = switch (kind) { case "sicbo", "pressdice" -> "6"; case "mines" -> "MINE"; case "scratch" -> "PRIZE_100"; default -> "PAIR_11"; };
            var privateSymbol = snap(2, true, List.of(new ArcadeGame.Cell(0, secret, false, true)), List.of(0), Map.of());
            var masked = snap(2, true, List.of(new ArcadeGame.Cell(0, "?", false, false)), List.of(0), Map.of());
            for (double t : new double[] {0, .17, .5, .83, 1}) {
                check(sample(catalog, kind, initial, privateSymbol, t).equals(sample(catalog, kind, initial, masked, t)), "Hidden cell changed motion: " + kind);
            }
        }
        check(sample(ArcadeModelCatalog.empty(), "sicbo", initial, initial, .5).slots().isEmpty(), "No-catalog animation did not fall back");
    }

    private static void timeline(ArcadeModelCatalog catalog, String kind, ArcadeGame.Snapshot a, ArcadeGame.Snapshot b) {
        var expected = ArcadeVisuals.project(catalog, kind, b, false);
        check(sample(catalog, kind, a, b, 1).equals(expected), "Timeline did not land on exact target: " + kind);
        check(sample(catalog, kind, a, b, -1).equals(sample(catalog, kind, a, b, 0)), "Negative fraction did not clamp");
        for (int step = 0; step <= 6; step++) {
            double t = step / 6.0;
            var frame = sample(catalog, kind, a, b, t);
            check(frame.equals(sample(catalog, kind, a, b, t)), "Non-deterministic frame: " + kind);
            check(frame.version() == expected.version() && frame.terminal() == expected.terminal(), "Frame weakened public epoch or phase");
            check(frame.slots().size() == ArcadeModelCatalog.extraCount(kind), "Animation changed slot budget");
            for (int i = 0; i < frame.slots().size(); i++) {
                check(p(frame, i).index() == i && p(frame, i).model().equals(p(expected, i).model()), "Animated slot used an invented or stale model: " + kind);
            }
        }
    }

    private static ArcadeVisualFrame sample(ArcadeModelCatalog c, String kind, ArcadeGame.Snapshot a, ArcadeGame.Snapshot b, double t) {
        return ArcadeVisuals.motionFrame(c, kind, a, b, t);
    }
    private static ArcadeVisualFrame.Pose p(ArcadeVisualFrame frame, int index) { return frame.slots().get(index); }
    private static ArcadeGame.Cell cell(int i, String symbol) { return new ArcadeGame.Cell(i, symbol, true, false); }
    private static ArcadeGame.Snapshot snap(long version, boolean over, List<ArcadeGame.Cell> cells, List<Integer> scores, Map<String, Long> numbers) {
        return new ArcadeGame.Snapshot(version, 1, 0, 1, over, scores, cells, Set.of(), numbers, Set.of());
    }
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks++;
    }
}
