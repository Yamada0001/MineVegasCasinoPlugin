package com.minevegascasino.plugin.verification;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.minevegascasino.plugin.games.arcade.core.ArcadeGame;
import com.minevegascasino.plugin.machine.ArcadeModelCatalog;
import com.minevegascasino.plugin.machine.ArcadeRig;
import com.minevegascasino.plugin.machine.ArcadeVisualFrame;
import com.minevegascasino.plugin.machine.ArcadeVisuals;
import com.minevegascasino.plugin.machine.Machine;
import com.minevegascasino.plugin.machine.MachineManager;
import java.io.ByteArrayInputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Serverless catalog/public-frame/ownership checks; no claim of client screenshots or live Folia exercise. */
public final class ArcadeVisualChecks {
    private static int checks;
    private ArcadeVisualChecks() {}
    public static void main(String[] args) throws Exception {
        Path root = args.length == 0 ? Path.of(".") : Path.of(args[0]);
        String json = Files.readString(root.resolve("src/main/resources/arcade-models.json"));
        ArcadeModelCatalog catalog = parse(json);
        budgets(catalog); hiddenInformation(catalog); publicFrames(catalog); variableBoards(catalog);
        coordinates(); entityVertices(catalog); scaleAndClamp(catalog); motionStart(); gate(); lifecycle(catalog); malformed(json); sourceBoundaries(root);
        System.out.println("ArcadeVisualChecks: " + checks + " catalog, public-state, entity-vertex, clamp and stale-callback checks passed");
    }
    private static ArcadeModelCatalog parse(String json) { return ArcadeModelCatalog.read(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8))); }
    private static void budgets(ArcadeModelCatalog catalog) {
        int[] budgets = {10, 31, 15, 13, 30, 28}; int i = 0;
        for (Machine.Kind kind : Machine.Kind.values()) if (kind.arcade()) {
            Machine machine = new Machine(kind, "test", "world", 0, 64, 0, 0);
            var game = catalog.game(kind.key());
            check(game != null && game.bodyIds().size() == 4, "Missing native body tiles");
            check(game.slots().size() == ArcadeModelCatalog.extraCount(kind.key()), "Wrong fixed extras");
            check(MachineManager.expectedEntities(machine) == budgets[i++], "Wrong total budget");
            check(kind.columns() == 2 && kind.rows() == 2 && kind.anchorColumn() == 0, "Arcade anchor drift");
            check(machine.hitCentreX() == .5F && machine.hitCentreZ() == .5F, "Hit center drift");
            var frame = ArcadeVisuals.project(catalog, kind.key(), null, true);
            check(frame.slots().size() == game.slots().size(), "Funding omitted slots");
            for (int slot = 0; slot < frame.slots().size(); slot++) check(frame.slots().get(slot).index() == slot, "Unstable slot index");
        }
        check(ArcadeVisuals.project(ArcadeModelCatalog.empty(), "sicbo", null, false).slots().isEmpty(), "Missing catalog fallback failed");
    }
    private static ArcadeGame.Snapshot snapshot(long version, boolean over, List<ArcadeGame.Cell> cells, List<Integer> scores, Map<String, Long> numbers) {
        return new ArcadeGame.Snapshot(version, 1, 0, 2, over, scores, cells, Set.of(), numbers, Set.of());
    }
    private static List<ArcadeGame.Cell> cells(int count, String symbol, boolean revealed) {
        List<ArcadeGame.Cell> result = new ArrayList<>();
        for (int i = 0; i < count; i++) result.add(new ArcadeGame.Cell(i, symbol, revealed, !revealed));
        return result;
    }
    private static void hiddenInformation(ArcadeModelCatalog catalog) {
        for (String key : List.of("sicbo", "mines", "scratch", "memory")) {
            int count = key.equals("sicbo") ? 3 : key.equals("mines") ? 25 : key.equals("scratch") ? 9 : 16;
            String secret = key.equals("sicbo") ? "6" : key.equals("mines") ? "MINE" : key.equals("scratch") ? "PRIZE_100" : "PAIR_11";
            var hidden = snapshot(1, false, cells(count, secret, false), List.of(0, 0), Map.of());
            var masked = snapshot(1, false, cells(count, "?", false), List.of(0, 0), Map.of());
            check(ArcadeVisuals.project(catalog, key, hidden, false).equals(ArcadeVisuals.project(catalog, key, masked, false)), "Hidden face leaked: " + key);
            check(ArcadeVisuals.project(catalog, key, hidden, true).equals(ArcadeVisuals.project(catalog, key, null, true)), "Funding exposed game state");
            var maliciousFinal = snapshot(2, true, cells(count, secret, false), List.of(0, 0), Map.of());
            var unknownFinal = snapshot(2, true, cells(count, "?", false), List.of(0, 0), Map.of());
            check(ArcadeVisuals.project(catalog, key, maliciousFinal, false).equals(ArcadeVisuals.project(catalog, key, unknownFinal, false)), "Over flag revealed private face");
        }
    }
    private static void publicFrames(ArcadeModelCatalog catalog) {
        var idle = ArcadeVisuals.project(catalog, "mines", null, false);
        for (var slot : catalog.game("mines").slots()) {
            var p = slot.position();
            check(p.equals(idle.slots().get(slot.index()).position()), "Mines pack and runtime placement disagree");
            check(p.x() == 6 + slot.index() % 5 * 5 && p.z() == 7.5 + slot.index() / 5 * 5,
                "Mines grid overlaps vault or table edge");
        }
        for (var state : Map.of("?", 7.525, "SAFE", 7.525, "CASHED", 7.525, "MINE", 6.0, "GEM", 6.575).entrySet()) {
            var board = snapshot(1, true, cells(25, state.getKey(), !state.getKey().equals("?")), List.of(0), Map.of());
            var frame = ArcadeVisuals.project(catalog, "mines", board, false);
            for (var pose : frame.slots()) {
                double bottom = pose.position().y() + (state.getValue() - 8) * pose.scale();
                check(Math.abs(bottom - 12) < 1e-6, "Floating or sunken mines piece: " + state.getKey());
            }
        }
        for (int die = 1; die <= 6; die++) {
            var s = snapshot(die, true, cells(3, Integer.toString(die), true), List.of(die*3), Map.of());
            var frame = ArcadeVisuals.project(catalog, "sicbo", s, false);
            for (int i = 0; i < 3; i++) check(frame.slots().get(i).model().equals(catalog.game("sicbo").model("die_"+die)), "Wrong actual die");
            check(frame.slots().get(3).position().equals(catalog.game("sicbo").slots().get(3).finishedPosition()), "Cup did not dock away from dice");
        }
        for (String state : List.of("PRIZE_0", "PRIZE_1", "PRIZE_2", "PRIZE_5", "PRIZE_20", "PRIZE_100", "FILLER_0", "FILLER_8")) {
            var frame = ArcadeVisuals.project(catalog, "scratch", snapshot(1, false, cells(9, state, true), List.of(0), Map.of()), false);
            check(frame.slots().getFirst().model().equals(catalog.game("scratch").model(state.toLowerCase(java.util.Locale.ROOT))), "Prize/filler confused");
        }
        var mines = ArcadeVisuals.project(catalog, "mines", snapshot(3, false, cells(25, "MINE", true), List.of(0), Map.of()), false);
        check(mines.slots().size() == 25 && mines.slots().stream().allMatch(p -> p.model().equals(catalog.game("mines").model("mine"))), "Not all 25 cells rendered");
        var press = ArcadeVisuals.project(catalog, "pressdice", snapshot(2, false, cells(1, "5", true), List.of(6, 0, 12, 1), Map.of("turnScore", 9L)), false);
        check(press.slots().get(0).model().equals(catalog.game("pressdice").model("die_5")), "Press die is not actual value");
        check(press.slots().get(3).model().equals(catalog.game("pressdice").model("bank")), "Banked score not shown");
        check(press.slots().get(4).model().equals(catalog.game("pressdice").model("bank_empty")), "Empty bank not shown");
        var unknown = ArcadeVisuals.project(catalog, "scratch", snapshot(4, false, cells(9, "INVENTED", true), List.of(0), Map.of()), false);
        check(unknown.slots().get(0).model().equals(catalog.game("scratch").model("covered")), "Unknown symbol not safely covered");
        check(ArcadeVisuals.interpolate(press, press, 1).equals(press), "Tween fails exact final frame");
    }
    private static void variableBoards(ArcadeModelCatalog catalog) {
        for (int count = 8; count <= 24; count += 2) {
            var frame = ArcadeVisuals.project(catalog, "memory", snapshot(count, false, cells(count, "PAIR_11", true), List.of(0, 0), Map.of()), false);
            check(frame.slots().size() == 24, "Memory budget changes with pairs");
            for (int i = 0; i < 24; i++) {
                check((frame.slots().get(i).scale() > ArcadeVisuals.HIDDEN) == (i < count), "Wrong active card slots");
                if (i < count) check(frame.slots().get(i).position().equals(catalog.game("memory").memoryLayouts().get(count).get(i)), "Memory layout mismatch");
            }
        }
        var idle = ArcadeVisuals.project(catalog, "memory", null, false);
        check(idle.slots().stream().filter(p -> p.scale() > ArcadeVisuals.HIDDEN).count() == 16, "Default board not 16 cards");
        for (int length = 2; length <= 16; length++) {
            var s = snapshot(length, false, List.of(), List.of(1, 2, 3, 4), Map.of("length", (long)length,
                "seat0Progress", (long)length, "seat1LastAction", (long)ArcadeGame.Action.RISK.ordinal(), "seat1LastDie", 1L, "seat2Treasure", 3L));
            var frame = ArcadeVisuals.project(catalog, "voyage", s, false);
            check(frame.slots().size() == 22, "Voyage entity count changed");
            for (int node = 0; node < 16; node++) check((frame.slots().get(node).scale() > ArcadeVisuals.HIDDEN) == (node < length), "Voyage node range wrong");
            var expected = ArcadeVisuals.pathPoint(catalog.game("voyage"), 1.0/length, 0, frame.slots().get(0).position().y());
            check(frame.slots().get(0).position().equals(expected), "First node overlaps harbor/off-by-one");
            check(frame.slots().get(20).scale() > ArcadeVisuals.HIDDEN && frame.slots().get(21).scale() > ArcadeVisuals.HIDDEN, "Storm/treasure absent");
        }
        var game = catalog.game("voyage");
        for (int step = 0; step <= 100; step++) for (double lane : game.shipLanes()) {
            var p = ArcadeVisuals.pathPoint(game, step/100.0, lane, 12);
            check(p.x() >= 0 && p.x() <= 32 && p.z() >= 0 && p.z() <= 32, "Ship lane outside rig");
        }
    }
    private static void coordinates() {
        for (int facing = 0; facing < 4; facing++) for (int x : new int[]{-16, -1, 0, 15, 16}) for (int z : new int[]{-16, -1, 0, 15, 16}) {
            Machine machine = new Machine(Machine.Kind.MEMORY, "same-name", "world", x, 60, z, facing*90);
            Set<String> expected = new HashSet<>();
            for (int tile = 0; tile < 4; tile++) {
                var p = ArcadeRig.bodyTranslation(facing, tile);
                check(p.y() == .5, "Body Y origin wrong");
                expected.add(((x+(int)p.x()) >> 4) + ":" + ((z+(int)p.z()) >> 4));
                var global = new ArcadeModelCatalog.Point(8+16*(tile%2), 8, 8+16*(tile/2));
                check(ArcadeRig.translation(facing, global).equals(p), "Dynamic/body coordinate frames disagree");
            }
            Set<String> actual = new HashSet<>(); for (int[] chunk : MachineManager.occupiedChunks(machine)) actual.add(chunk[0]+":"+chunk[1]);
            check(actual.equals(expected), "Occupied chunk footprint disagrees with body centers");
        }
        check(ArcadeRig.translation(0, new ArcadeModelCatalog.Point(8, 12, 8)).y() == .75, "Dynamic Y received extra .5");
    }
    /** Exercise the actual package-private production transforms, not a copy of their quaternion formula. */
    private static void entityVertices(ArcadeModelCatalog catalog) throws Exception {
        Method body = ArcadeRig.class.getDeclaredMethod("bodyTransform", float.class, int.class);
        Method pose = ArcadeRig.class.getDeclaredMethod("poseTransform", float.class, ArcadeVisualFrame.Pose.class, boolean.class);
        body.setAccessible(true); pose.setAccessible(true);
        int games = 0, rejectedBodies = 0, rejectedPoses = 0;
        // Unequal coordinates and oriented edges distinguish a half-turn from unchanged symmetric bounds.
        float[][] probes = {{1, 3, 5}, {14, 9, 5}, {1, 3, 13}, {0, 12, 2}, {16, 12, 2}};
        for (Machine.Kind kind : Machine.Kind.values()) if (kind.arcade()) {
            games++;
            for (int facing = 0; facing < 4; facing++) {
                for (int tile = 0; tile < 4; tile++) {
                    Transformation actual = (Transformation)body.invoke(null, facing * 90F, tile);
                    Vector3f center = facingPoint(facing, tile % 2, .5, tile / 2);
                    assertVertices(actual, facing, center, 1, 0, probes, kind.key() + " body " + tile);
                    // A true mutation: remove the server compensation while retaining client Y180.
                    check(!verticesMatch(withoutCompensation(actual), facing, center, 1, 0, probes), "Uncompensated body mutant survived");
                    rejectedBodies++;
                }
                var frame = ArcadeVisuals.project(catalog, kind.key(), null, false);
                for (var original : frame.slots()) {
                    // Nonzero pose yaw and non-unit scale also cover ships/animated/public pieces.
                    for (double yaw : new double[]{original.yaw(), 37, -91}) {
                        double scale = original.scale() > ArcadeVisuals.HIDDEN ? original.scale() * .73 : .61;
                        var tested = new ArcadeVisualFrame.Pose(original.index(), original.model(), original.position(), scale, yaw);
                        Transformation actual = (Transformation)pose.invoke(null, facing * 90F, tested, true);
                        var p = tested.position();
                        Vector3f center = facingPoint(facing, (p.x()-8)/16, p.y()/16, (p.z()-8)/16);
                        assertVertices(actual, facing, center, scale, yaw, probes, kind.key() + " slot " + original.index());
                        check(!verticesMatch(withoutCompensation(actual), facing, center, scale, yaw, probes), "Uncompensated pose mutant survived");
                        rejectedPoses++;
                        Transformation hidden = (Transformation)pose.invoke(null, facing * 90F, tested, false);
                        assertVertices(hidden, facing, center, ArcadeVisuals.HIDDEN, yaw, probes, "Models-disabled pose");
                    }
                }
            }
        }
        check(games == 6 && rejectedBodies == 96 && rejectedPoses > 0, "Incomplete six-game/four-facing mutation coverage");
        System.out.println("EntityVertexChecks: six games x four facings; " + rejectedBodies + " body and " + rejectedPoses + " dynamic uncompensated mutants rejected");
    }
    private static Transformation withoutCompensation(Transformation source) {
        return new Transformation(new Vector3f(source.getTranslation()), new Quaternionf(source.getLeftRotation()).rotateY(-(float)Math.PI),
            new Vector3f(source.getScale()), new Quaternionf(source.getRightRotation()));
    }
    private static Vector3f clientVertex(Transformation transform, float[] vertex) {
        // Model origin -> item_display client Y180 -> right quaternion -> scale -> left quaternion -> translation.
        Vector3f result = new Vector3f(vertex[0]-8, vertex[1]-8, vertex[2]-8).div(16);
        new Quaternionf().rotationY((float)Math.PI).transform(result);
        transform.getRightRotation().transform(result); result.mul(transform.getScale());
        transform.getLeftRotation().transform(result); return result.add(transform.getTranslation());
    }
    private static Vector3f facingPoint(int facing, double x, double y, double z) {
        return switch (facing) {
            case 1 -> new Vector3f((float)-z, (float)y, (float)x);
            case 2 -> new Vector3f((float)-x, (float)y, (float)-z);
            case 3 -> new Vector3f((float)z, (float)y, (float)-x);
            default -> new Vector3f((float)x, (float)y, (float)z);
        };
    }
    private static Vector3f idealVertex(int facing, Vector3f center, double scale, double yaw, float[] vertex) {
        double x = (vertex[0]-8)*scale/16, y = (vertex[1]-8)*scale/16, z = (vertex[2]-8)*scale/16;
        double radians = Math.toRadians(yaw), c = Math.cos(radians), s = Math.sin(radians);
        return facingPoint(facing, c*x+s*z, y, -s*x+c*z).add(center);
    }
    private static boolean verticesMatch(Transformation actual, int facing, Vector3f center, double scale, double yaw, float[][] probes) {
        for (float[] probe : probes) if (clientVertex(actual, probe).distance(idealVertex(facing, center, scale, yaw, probe)) > 2e-6) return false;
        return true;
    }
    private static void assertVertices(Transformation actual, int facing, Vector3f center, double scale, double yaw, float[][] probes, String label) {
        check(verticesMatch(actual, facing, center, scale, yaw, probes), "Vertex chain mismatch: " + label + " facing " + facing);
        Vector3f edge = clientVertex(actual, probes[1]).sub(clientVertex(actual, probes[0]));
        Vector3f expected = idealVertex(facing, center, scale, yaw, probes[1]).sub(idealVertex(facing, center, scale, yaw, probes[0]));
        check(edge.distance(expected) < 2e-6, "Directed asymmetric edge reversed: " + label);
    }
    private static void scaleAndClamp(ArcadeModelCatalog catalog) {
        var voyage = catalog.game("voyage");
        for (double outside : new double[]{-100, -.1, 1.1, 100}) {
            double end = outside < 0 ? 0 : 1;
            check(ArcadeVisuals.pathPoint(voyage, outside, .4, 12).equals(ArcadeVisuals.pathPoint(voyage, end, .4, 12)), "Path point clamp changed endpoint");
            check(ArcadeVisuals.pathYaw(voyage, outside) == ArcadeVisuals.pathYaw(voyage, end), "Path yaw clamp changed tangent");
        }
        var game = catalog.game("pressdice");
        for (int seatCount = 0; seatCount <= 5; seatCount++) {
            List<Integer> scores = new ArrayList<>(List.of(-20, 0, 25, 500, 900).subList(0, seatCount));
            for (int round : new int[]{-8, 1, 2, 4, 50}) {
                var state = new ArcadeGame.Snapshot(1, 1, 0, round, false, scores, cells(1, "5", true), Set.of(), Map.of(), Set.of());
                var frame = ArcadeVisuals.project(catalog, "pressdice", state, false);
                for (var slot : game.slots()) {
                    var projected = frame.slots().get(slot.index());
                    if (slot.role().equals("bank")) {
                        boolean occupied = slot.ordinal() < Math.min(4, seatCount);
                        int score = occupied ? Math.max(0, scores.get(slot.ordinal())) : 0;
                        double expected = occupied ? slot.visibleScale() * (1 + Math.min(50, score)/100.0) : ArcadeVisuals.HIDDEN;
                        check(Math.abs(projected.scale()-expected) < 1e-12, "seatScale lost hidden/visible/bank-score semantics");
                        check(projected.model().equals(game.model(score > 0 ? "bank" : "bank_empty")), "Bank score/public model drift");
                    } else if (slot.role().equals("turn")) {
                        int offset = round <= 1 ? 0 : round >= 4 ? 3 : round-1;
                        check(projected.position().equals(ArcadeVisuals.offset(slot.position(), offset*.7, 0, 0)), "Round indicator clamp drift");
                    }
                }
            }
        }
        var from = new ArcadeVisualFrame(1, false, List.of(new ArcadeVisualFrame.Pose(0, "a", new ArcadeModelCatalog.Point(2, 3, 4), .5, 0)));
        var to = new ArcadeVisualFrame(2, false, List.of(new ArcadeVisualFrame.Pose(0, "b", new ArcadeModelCatalog.Point(7, 8, 9), .8, 90)));
        check(ArcadeVisuals.interpolate(from, to, -2).equals(ArcadeVisuals.interpolate(from, to, 0)), "Negative tween fraction no longer clamps");
        check(ArcadeVisuals.interpolate(from, to, 2) == to, "Completed tween no longer returns exact target");
        var noSeats = ArcadeVisuals.project(catalog, "voyage", null, false);
        for (var slot : voyage.slots()) if (slot.role().equals("ship")) check(noSeats.slots().get(slot.index()).scale() == ArcadeVisuals.HIDDEN, "Idle seatScale showed an unoccupied ship");
        for (int seats = 1; seats <= 4; seats++) {
            var state = snapshot(1, false, List.of(), java.util.Collections.nCopies(seats, 0), Map.of());
            var frame = ArcadeVisuals.project(catalog, "voyage", state, false);
            for (var slot : voyage.slots()) if (slot.role().equals("ship")) check(frame.slots().get(slot.index()).scale() == (slot.ordinal() < seats ? slot.visibleScale() : ArcadeVisuals.HIDDEN), "Ship seatScale occupancy drift");
        }
    }
    private static void motionStart() {
        var before = new ArcadeVisualFrame(1, false, List.of(new ArcadeVisualFrame.Pose(0, "covered", new ArcadeModelCatalog.Point(2, 14, 2), 1, 0)));
        var after = new ArcadeVisualFrame(2, false, List.of(new ArcadeVisualFrame.Pose(0, "public-face", new ArcadeModelCatalog.Point(12, 15, 12), 1, 90)));
        var start = ArcadeRig.startFrame(before, after, true);
        check(start.slots().getFirst().position().equals(before.slots().getFirst().position()), "Animation jumped to destination before starting");
        check(start.slots().getFirst().model().equals("public-face") && start.version() == 2, "Start frame restored an old/secret model or epoch");
        check(ArcadeRig.startFrame(before, after, false) == after, "Disabled animation did not apply final pose immediately");
        check(ArcadeRig.startFrame(null, after, true) == after, "First frame tried to animate from a nonexistent pose");
        var terminal = new ArcadeVisualFrame(3, true, after.slots());
        check(ArcadeRig.startFrame(before, terminal, true) == terminal, "Terminal frame was delayed behind a cosmetic animation");
        double previous = start.slots().getFirst().position().x();
        for (int step = 1; step <= 5; step++) {
            var tween = ArcadeVisuals.interpolate(before, after, step / 5.0);
            double current = tween.slots().getFirst().position().x();
            check(current >= previous && current <= 12, "Animation moved backwards after its initial frame");
            previous = current;
        }
    }
    private static void gate() {
        UUID machine = UUID.randomUUID(), round = UUID.randomUUID(); List<UUID> slots = List.of(UUID.randomUUID(), UUID.randomUUID());
        var captured = new ArcadeVisualFrame.Token(machine, round, 4, 9, slots);
        int[] writes = {0}, repairs = {0}, spawns = {0};
        java.util.function.Consumer<ArcadeVisualFrame.Token> callback = live -> {
            if (captured.permits(live.machineToken(), live.roundId(), live.version(), live.generation(), live.slotIds())) writes[0]++;
        };
        callback.accept(new ArcadeVisualFrame.Token(UUID.randomUUID(), round, 4, 9, slots)); // same-name replacement
        callback.accept(new ArcadeVisualFrame.Token(machine, UUID.randomUUID(), 4, 9, slots));
        callback.accept(new ArcadeVisualFrame.Token(machine, round, 5, 9, slots));
        callback.accept(new ArcadeVisualFrame.Token(machine, round, 4, 10, slots));
        callback.accept(new ArcadeVisualFrame.Token(machine, round, 4, 9, List.of(slots.get(0), UUID.randomUUID())));
        check(writes[0] == 0 && repairs[0] == 0 && spawns[0] == 0, "Old callback wrote or repaired/spawned");
        callback.accept(captured); check(writes[0] == 1, "Valid binding cannot render");
        try { captured.slotIds().add(UUID.randomUUID()); throw new AssertionError("Mutable token"); }
        catch (UnsupportedOperationException expected) { checks++; }
    }
    /** Real ArcadeRig and Sched calls; entity lookup is controlled, not a second copy of the lifecycle. */
    private static void lifecycle(ArcadeModelCatalog catalog) throws Exception {
        try (VisualFixture f = new VisualFixture(catalog, Machine.Kind.VOYAGE, 40, true)) {
            f.sync(UUID.randomUUID(), true);
            f.lookupFailure = true;
            try { f.finish(false); } catch (java.lang.reflect.InvocationTargetException ex) {
                check(ex.getCause() instanceof IllegalStateException, "Unexpected terminal-write failure");
            }
            f.lookupFailure = false;
            f.advance(40);
            check(f.idle(), "A failed terminal entity lookup abandoned the result reset");
        }
        for (Machine.Kind kind : Machine.Kind.values()) if (kind.arcade()) {
            for (int delay : new int[]{0, 40, 200}) for (boolean animations : new boolean[]{false, true}) {
                try (VisualFixture f = new VisualFixture(catalog, kind, delay, animations)) {
                    f.sync(UUID.randomUUID(), false); f.sync(f.round, true); f.finish(false);
                    if (delay > 0) {
                        f.advance(delay - 1);
                        check(!f.idle() && f.frame().terminal(), "Result disappeared before configured retention: " + kind);
                        f.advance(1);
                    }
                    check(f.idle(), "Result never returned to exact idle projection: " + kind + "/" + delay);
                    check(f.selfCancellations == 0, "One-shot visual callback cancelled itself");
                    check(f.pending() == 0, "Completed visual lifetime leaked a callback");
                }
                try (VisualFixture f = new VisualFixture(catalog, kind, delay, animations)) {
                    f.sync(UUID.randomUUID(), false); f.finish(true);
                    check(f.idle() && f.pending() == 0, "Cancellation retained non-terminal state");
                    f.sync(UUID.randomUUID(), true); f.finish(true);
                    check(f.idle() && f.pending() == 0, "Cancelled terminal state waited for result delay");
                }
            }
        }
        try (VisualFixture f = new VisualFixture(catalog, Machine.Kind.VOYAGE, 40, true)) {
            f.deferEntities();
            f.sync(UUID.randomUUID(), false);
            var moving = List.copyOf(f.entityCallbacks); f.entityCallbacks.clear();
            f.sync(f.round, true); f.finish(false);
            var terminal = List.copyOf(f.entityCallbacks); f.entityCallbacks.clear();
            f.advance(40);
            var idle = List.copyOf(f.entityCallbacks); f.entityCallbacks.clear();
            moving.forEach(Runnable::run); terminal.forEach(Runnable::run);
            check(f.acceptedEntityCallbacks == 0, "Delayed motion/result entity-owner writes survived idle epoch");
            idle.forEach(Runnable::run);
            check(f.idle() && f.acceptedEntityCallbacks == f.machine.extras.size(), "Idle epoch did not reach each entity owner");
            f.sync(UUID.randomUUID(), false); var old = List.copyOf(f.entityCallbacks); f.entityCallbacks.clear();
            f.sync(UUID.randomUUID(), false); int before = f.acceptedEntityCallbacks;
            old.forEach(Runnable::run);
            check(f.acceptedEntityCallbacks == before, "Old entity callback overwrote a new round");
            var newest = List.copyOf(f.entityCallbacks); f.machine.renewToken();
            newest.forEach(Runnable::run);
            check(f.acceptedEntityCallbacks == before, "Retired entity callback survived reload");
        }
        for (boolean animations : new boolean[]{false, true}) {
            try (VisualFixture f = new VisualFixture(catalog, Machine.Kind.PRESSDICE, 40, animations)) {
                f.sync(UUID.randomUUID(), true); f.finish(false);
                f.lookupFailure = true; f.advance(2); f.lookupFailure = false; f.advance(38);
                check(f.idle(), "Failed settle animation abandoned the independent reset");
            }
            try (VisualFixture f = new VisualFixture(catalog, Machine.Kind.VOYAGE, 200, animations)) {
                f.sync(UUID.randomUUID(), false);
                f.sync(f.round, snapshot(3, false, List.of(), List.of(3, 2), Map.of("seat0Progress", 2L, "length", 8L)));
                check(f.pending() == (animations ? 1 : 0), "Motion toggle did not control the real scheduler");
                f.advance(2);
                f.sync(f.round, true); f.finish(false);
                var oldTasks = List.copyOf(f.tasks);
                UUID nextRound = UUID.randomUUID(); f.sync(nextRound, false);
                var expected = f.frame();
                for (var task : oldTasks) task.action.run(); // Deliberately deliver cancelled callbacks.
                f.advance(250);
                check(f.frame().equals(expected) && f.round().equals(nextRound), "Old result reset overwrote the next round");
                f.finish(true); check(f.idle(), "Next-round cancellation did not reset");
                f.sync(UUID.randomUUID(), true); f.finish(false);
                oldTasks = List.copyOf(f.tasks); f.machine.renewToken();
                var retiredFrame = f.frame();
                for (var task : oldTasks) task.action.run();
                check(f.frame().equals(retiredFrame) && f.pending() == 0, "Reloaded rig accepted an old callback");
            }
        }
    }
    private static java.lang.reflect.Field field(Class<?> type, String name) throws Exception {
        var field = type.getDeclaredField(name); field.setAccessible(true); return field;
    }
    private static final class VisualFixture implements AutoCloseable {
        final Machine machine;
        final ArcadeRig rig;
        final ArcadeModelCatalog catalog;
        final Object previousServer;
        final List<VisualTask> tasks = new ArrayList<>();
        final List<Runnable> entityCallbacks = new ArrayList<>();
        final Map<UUID, org.bukkit.entity.ItemDisplay> entities = new java.util.HashMap<>();
        int acceptedEntityCallbacks;
        long now;
        UUID round;
        boolean lookupFailure;
        int selfCancellations;
        VisualTask running;
        VisualFixture(ArcadeModelCatalog catalog, Machine.Kind kind, int ticks, boolean animations) throws Exception {
            this.catalog = catalog;
            var unsafe = (sun.misc.Unsafe) field(sun.misc.Unsafe.class, "theUnsafe").get(null);
            var plugin = (com.minevegascasino.plugin.MineVegasCasinoPlugin) unsafe.allocateInstance(com.minevegascasino.plugin.MineVegasCasinoPlugin.class);
            var manager = (MachineManager) unsafe.allocateInstance(MachineManager.class);
            machine = new Machine(kind, "visual-lifetime", "absent-fixture-world", 0, 64, 0, 0);
            for (int i = 0; i < ArcadeModelCatalog.extraCount(kind.key()); i++) machine.extras.add(UUID.randomUUID());
            field(MachineManager.class, "machines").set(manager, new java.util.concurrent.ConcurrentHashMap<>(Map.of(machine.name, machine)));
            field(plugin.getClass(), "machines").set(plugin, manager);
            var service = (com.minevegascasino.plugin.games.arcade.ArcadeService) unsafe.allocateInstance(com.minevegascasino.plugin.games.arcade.ArcadeService.class);
            field(service.getClass(), "config").set(service, new com.minevegascasino.plugin.games.arcade.ArcadeConfig(true, 30, 200, 80,
                com.minevegascasino.plugin.games.arcade.core.Rules.defaults(),
                new com.minevegascasino.plugin.games.arcade.ArcadeVisualSettings(true, true, animations, ticks)));
            field(plugin.getClass(), "arcade").set(plugin, service);
            var scheduler = (org.bukkit.scheduler.BukkitScheduler) java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{org.bukkit.scheduler.BukkitScheduler.class}, (proxy, method, args) -> {
                    if (method.getName().equals("runTask")) {
                        entityCallbacks.add((Runnable) args[1]); return null;
                    }
                    if (!method.getName().equals("runTaskLater")) throw new AssertionError("Unexpected visual scheduler access: " + method.getName());
                    VisualTask task = new VisualTask((Runnable) args[1], now + ((Number) args[2]).longValue()); tasks.add(task);
                    return java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{org.bukkit.scheduler.BukkitTask.class},
                        (taskProxy, taskMethod, taskArgs) -> {
                            if (!taskMethod.getName().equals("cancel")) throw new AssertionError("Unexpected visual task access");
                            task.cancelled = true; if (running == task) selfCancellations++; return null;
                        });
                });
            var server = (org.bukkit.Server) java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{org.bukkit.Server.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getWorld" -> null;
                    case "getEntity" -> { if (lookupFailure) throw new IllegalStateException("fixture entity lookup unavailable"); yield entities.get(args[0]); }
                    case "getScheduler" -> scheduler;
                    case "isPrimaryThread" -> false;
                    default -> throw new AssertionError("Unexpected visual server access: " + method.getName());
                });
            field(org.bukkit.plugin.java.JavaPlugin.class, "server").set(plugin, server);
            var logger = java.util.logging.Logger.getAnonymousLogger(); logger.setLevel(java.util.logging.Level.OFF);
            field(org.bukkit.plugin.java.JavaPlugin.class, "logger").set(plugin, logger);
            previousServer = field(org.bukkit.Bukkit.class, "server").get(null); field(org.bukkit.Bukkit.class, "server").set(null, server);
            var constructor = ArcadeRig.class.getDeclaredConstructor(plugin.getClass(), MachineManager.class, Machine.class, ArcadeModelCatalog.class);
            constructor.setAccessible(true); rig = constructor.newInstance(plugin, manager, machine, catalog);
            field(Machine.class, "arcadeRig").set(machine, rig);
        }
        void deferEntities() {
            for (UUID id : machine.extras) entities.put(id, (org.bukkit.entity.ItemDisplay) java.lang.reflect.Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{org.bukkit.entity.ItemDisplay.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "isValid" -> true;
                    case "getUniqueId" -> id;
                    case "getScoreboardTags" -> Set.of(machine.instanceTag());
                    case "setInterpolationDelay" -> {
                        acceptedEntityCallbacks++;
                        // Observe entry past the production UUID/sequence/epoch guards; do not
                        // pretend that a serverless proxy supplies the client's item factory.
                        throw new IllegalStateException("fixture stops before client item creation");
                    }
                    default -> throw new AssertionError("Unexpected display access: " + method.getName());
                }));
        }
        void sync(UUID roundId, boolean terminal) throws Exception {
            String symbol = switch (machine.kind) { case MINES -> "MINE"; case MEMORY -> "PAIR_1"; case SCRATCH -> "PRIZE_100"; default -> "6"; };
            var state = snapshot(terminal ? 2 : 1, terminal, cells(24, symbol, true), List.of(5, 3),
                Map.of("seat0Progress", 8L, "seat1Progress", 4L, "length", 8L, "seat0Treasure", 3L));
            this.sync(roundId, state);
        }
        void sync(UUID roundId, ArcadeGame.Snapshot state) throws Exception {
            round = roundId;
            var method = ArcadeRig.class.getDeclaredMethod("sync", UUID.class, ArcadeGame.Snapshot.class, boolean.class); method.setAccessible(true);
            method.invoke(rig, roundId, state, false);
        }
        void finish(boolean cancelled) throws Exception {
            var method = ArcadeRig.class.getDeclaredMethod("finish", UUID.class, boolean.class); method.setAccessible(true); method.invoke(rig, round, cancelled);
        }
        ArcadeVisualFrame frame() throws Exception { return (ArcadeVisualFrame) field(ArcadeRig.class, "frame").get(rig); }
        UUID round() throws Exception { return (UUID) field(ArcadeRig.class, "visualRound").get(rig); }
        boolean idle() throws Exception { return frame().equals(ArcadeVisuals.project(catalog, machine.kind.key(), null, false)); }
        int pending() { return (int) tasks.stream().filter(task -> !task.cancelled && !task.ran).count(); }
        void advance(long ticks) {
            long end = now + ticks;
            for (;;) {
                VisualTask next = tasks.stream().filter(task -> !task.cancelled && !task.ran && task.at <= end)
                    .min(java.util.Comparator.comparingLong(task -> task.at)).orElse(null);
                if (next == null) break;
                now = next.at; next.ran = true; running = next;
                try { next.action.run(); } finally { running = null; }
            }
            now = end;
        }
        @Override public void close() throws Exception {
            var method = ArcadeRig.class.getDeclaredMethod("cancel"); method.setAccessible(true); method.invoke(rig);
            field(org.bukkit.Bukkit.class, "server").set(null, previousServer);
        }
    }
    private static final class VisualTask {
        final Runnable action;
        final long at;
        boolean cancelled, ran;
        VisualTask(Runnable action, long at) { this.action = action; this.at = at; }
    }
    private static void malformed(String json) {
        for (String field : List.of("schema", "surface_y")) {
            JsonObject changed = JsonParser.parseString(json).getAsJsonObject(); changed.addProperty(field, -1);
            try { parse(changed.toString()); throw new AssertionError("Bad catalog accepted"); } catch (IllegalArgumentException expected) { checks++; }
        }
        JsonObject changed = JsonParser.parseString(json).getAsJsonObject();
        changed.getAsJsonObject("games").getAsJsonObject("mines").addProperty("extra_count", 24);
        try { parse(changed.toString()); throw new AssertionError("Missing tail accepted"); } catch (IllegalArgumentException expected) { checks++; }
    }
    private static void sourceBoundaries(Path root) throws Exception {
        String pure = Files.readString(root.resolve("src/main/java/com/minevegascasino/plugin/machine/ArcadeVisuals.java"));
        check(!pure.contains("ArcadeGames") && !pure.contains(".snapshot(") && !pure.contains("java.util.Random") && !pure.contains(".seed("), "Projection coupled to private core");
        String rig = Files.readString(root.resolve("src/main/java/com/minevegascasino/plugin/machine/ArcadeRig.java"));
        check(!rig.contains(".ensure(") && !rig.contains(".spawn("), "Visual callback can resurrect machine");
        String manager = Files.readString(root.resolve("src/main/java/com/minevegascasino/plugin/machine/MachineManager.java"));
        check(manager.contains("var1.parts.size() == 4") && manager.contains("var1.extras.size() == ArcadeModelCatalog.extraCount"), "Partial tail considered complete");
    }
    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); checks++; }
}
