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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Serverless catalog/public-frame/ownership checks; no claim of client screenshots or live Folia exercise. */
public final class ArcadeVisualChecks {
    private static int checks;
    private ArcadeVisualChecks() {}
    public static void main(String[] args) throws Exception {
        Path root = args.length == 0 ? Path.of(".") : Path.of(args[0]);
        String json = Files.readString(root.resolve("src/main/resources/arcade-models.json"));
        ArcadeModelCatalog catalog = parse(json);
        budgets(catalog); hiddenInformation(catalog); publicFrames(catalog); variableBoards(catalog);
        coordinates(); motionStart(); gate(); malformed(json); sourceBoundaries(root);
        System.out.println("ArcadeVisualChecks: " + checks + " catalog, public-state, coordinate and stale-callback checks passed");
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
