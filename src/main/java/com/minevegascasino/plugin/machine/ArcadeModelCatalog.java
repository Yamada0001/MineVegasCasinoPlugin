package com.minevegascasino.plugin.machine;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Validated, immutable schema-2 catalog. No model identifiers are synthesized at runtime. */
public final class ArcadeModelCatalog {
    public record Point(double x, double y, double z) {
        public Point { if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) throw new IllegalArgumentException("Non-finite point"); }
    }
    public record Slot(int index, String role, int ordinal, Point position, double scale,
                       double visibleScale, String initialModel, Point finishedPosition, double finishedScale) {}
    public record Game(List<String> bodyIds, List<Slot> slots, Map<String, String> models,
                       Map<Integer, List<Point>> memoryLayouts, List<Point> voyagePath, List<Double> shipLanes) {
        public Game {
            bodyIds = List.copyOf(bodyIds); slots = List.copyOf(slots); models = Map.copyOf(models);
            Map<Integer, List<Point>> layouts = new HashMap<>();
            memoryLayouts.forEach((key, value) -> layouts.put(key, List.copyOf(value)));
            memoryLayouts = Map.copyOf(layouts); voyagePath = List.copyOf(voyagePath); shipLanes = List.copyOf(shipLanes);
        }
        public String model(String state) { return models.get(state); }
    }
    private final Map<String, Game> games;
    private final Map<String, Double> bottomOffsets;
    private ArcadeModelCatalog(Map<String, Game> games, Map<String, Double> bottomOffsets) {
        this.games = Map.copyOf(games);
        this.bottomOffsets = Map.copyOf(bottomOffsets);
    }
    public static ArcadeModelCatalog empty() { return new ArcadeModelCatalog(Map.of(), Map.of()); }
    Point onSurface(Point position, String model, double scale) {
        // Model coordinates are in sixteenths. The pivot, not the mesh bottom, is at position.y.
        return new Point(position.x(), 12 + bottomOffsets.get(model) * scale, position.z());
    }
    public Game game(String key) { return games.get(key); }
    public static int extraCount(String key) {
        return switch (key) { case "sicbo" -> 4; case "mines" -> 25; case "scratch" -> 9;
            case "pressdice" -> 7; case "memory" -> 24; case "voyage" -> 22; default -> 0; };
    }
    public static ArcadeModelCatalog read(InputStream stream) {
        if (stream == null) throw new IllegalArgumentException("Missing arcade-models.json");
        JsonObject root = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
        require(integer(root, "schema") == 2 && number(root, "surface_y") == 12, "Catalog coordinate version");
        require(point(root.getAsJsonArray("origin")).equals(new Point(8, 8, 8)), "Catalog origin");
        require("+Z".equals(root.get("front").getAsString()), "Catalog front");
        Set<String> ids = new HashSet<>();
        for (JsonElement value : root.getAsJsonArray("all_item_ids")) {
            String id = value.getAsString();
            require(id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+") && ids.add(id), "Duplicate/invalid item ID");
        }
        Map<String, Double> bottomOffsets = new HashMap<>();
        JsonObject info = root.getAsJsonObject("model_info");
        for (String id : ids) {
            JsonObject entry = info.getAsJsonObject(id);
            require(entry != null && integer(entry, "elements") > 0, "Missing model metadata");
            JsonObject bounds = entry.getAsJsonObject("bounds");
            Point min = point(bounds.getAsJsonArray("min")), max = point(bounds.getAsJsonArray("max"));
            require(min.x <= max.x && min.y <= max.y && min.z <= max.z, "Invalid model bounds");
            bottomOffsets.put(id, 8 - min.y());
            String kind = entry.get("kind").getAsString();
            require(kind.equals("body") || kind.equals("dynamic"), "Invalid model kind");
            if (kind.equals("body")) require(min.x >= 0 && min.z >= 0 && min.y >= 0
                && max.x <= 16 && max.z <= 16 && max.y <= 30, "Body outside tile bounds");
        }
        Map<String, Game> games = new LinkedHashMap<>();
        JsonObject entries = root.getAsJsonObject("games");
        for (String key : List.of("sicbo", "mines", "scratch", "pressdice", "memory", "voyage")) {
            JsonObject entry = entries.getAsJsonObject(key);
            require(entry != null && integer(entry, "extra_count") == extraCount(key), "Wrong entity budget: " + key);
            List<String> body = new ArrayList<>();
            for (JsonElement value : entry.getAsJsonArray("body_ids")) {
                String id = value.getAsString(); require(ids.contains(id), "Unknown body model"); body.add(id);
                require(info.getAsJsonObject(id).get("kind").getAsString().equals("body"), "Wrong body kind");
            }
            require(body.size() == 4 && new HashSet<>(body).size() == 4, "Four unique body tiles required");
            Map<String, String> models = new HashMap<>();
            for (var model : entry.getAsJsonObject("models").entrySet()) {
                String id = model.getValue().getAsString(); require(ids.contains(id), "Unknown dynamic model");
                require(info.getAsJsonObject(id).get("kind").getAsString().equals("dynamic"), "Wrong dynamic kind");
                models.put(model.getKey(), id);
            }
            List<Slot> slots = new ArrayList<>();
            Map<String, Integer> ordinals = new HashMap<>();
            for (JsonElement value : entry.getAsJsonArray("slots")) {
                JsonObject slot = value.getAsJsonObject();
                int index = integer(slot, "index"), ordinal = integer(slot, "ordinal");
                String role = slot.get("role").getAsString(), initial = slot.get("initial_model").getAsString();
                require(index == slots.size() && ordinal == ordinals.getOrDefault(role, 0), "Non-contiguous slot");
                require(role.equals(roleFor(key, index)), "Unexpected slot role");
                ordinals.put(role, ordinal + 1);
                double scale = number(slot, "scale"), visible = number(slot, "visible_scale");
                require(scale > 0 && scale <= 2 && visible > 0 && visible <= 2 && models.containsValue(initial), "Invalid initial slot");
                Point position = point(slot.getAsJsonArray("position"));
                require(position.x >= 0 && position.x <= 32 && position.y >= 0 && position.y <= 30
                    && position.z >= 0 && position.z <= 32, "Slot outside rig");
                String safe = switch (role) { case "die" -> "die_0"; case "cell" -> "covered";
                    case "card" -> "back"; case "bank" -> "bank_empty"; default -> null; };
                if (safe != null) require(initial.equals(models.get(safe)), "Initial slot must be public/unknown");
                Point finishedPosition = slot.has("finished_position") ? point(slot.getAsJsonArray("finished_position")) : position;
                double finishedScale = slot.has("finished_scale") ? number(slot, "finished_scale") : visible;
                require(finishedScale > 0 && finishedScale <= 2, "Invalid finished scale");
                slots.add(new Slot(index, role, ordinal, position, scale, visible, initial, finishedPosition, finishedScale));
            }
            require(slots.size() == extraCount(key), "Wrong slot count");
            requireStates(key, models);
            Map<Integer, List<Point>> layouts = new HashMap<>();
            if (key.equals("memory")) for (int count = 8; count <= 24; count += 2) {
                List<Point> points = points(entry.getAsJsonObject("memory_layouts").getAsJsonArray(Integer.toString(count)));
                require(points.size() == count, "Invalid memory layout"); layouts.put(count, points);
            }
            List<Point> path = new ArrayList<>(); List<Double> lanes = new ArrayList<>();
            if (key.equals("voyage")) {
                require("arc_length_linear".equals(entry.get("path_interpolation").getAsString()), "Unknown path interpolation");
                for (JsonElement p : entry.getAsJsonArray("voyage_path")) {
                    JsonArray pair = p.getAsJsonArray(); require(pair.size() == 2, "Invalid path point");
                    path.add(new Point(pair.get(0).getAsDouble(), 12, pair.get(1).getAsDouble()));
                }
                require(path.size() >= 2 && path.size() <= 64, "Invalid voyage path");
                double distance = 0;
                for (int i = 1; i < path.size(); i++) distance += Math.hypot(path.get(i).x-path.get(i-1).x, path.get(i).z-path.get(i-1).z);
                require(distance > 0 && Double.isFinite(distance), "Empty voyage path");
                for (JsonElement lane : entry.getAsJsonArray("ship_lane_offsets")) {
                    double v = lane.getAsDouble(); require(Double.isFinite(v) && Math.abs(v) <= 4, "Invalid lane"); lanes.add(v);
                }
                require(lanes.size() == 4, "Four ship lanes required");
            }
            games.put(key, new Game(body, slots, models, layouts, path, lanes));
        }
        return new ArcadeModelCatalog(games, bottomOffsets);
    }
    private static void requireStates(String key, Map<String, String> models) {
        List<String> states = new ArrayList<>(switch (key) {
            case "sicbo" -> List.of("cup"); case "mines" -> List.of("covered", "safe", "gem", "mine", "cashed");
            case "scratch" -> List.of("covered", "prize_0", "prize_1", "prize_2", "prize_5", "prize_20", "prize_100");
            case "pressdice" -> List.of("turn", "crown", "bank", "bank_empty", "bust");
            case "memory" -> List.of("back", "matched");
            case "voyage" -> List.of("node", "node_active", "node_finish", "storm", "treasure"); default -> List.of(); });
        if (key.equals("sicbo") || key.equals("pressdice")) for (int i = 0; i <= 6; i++) states.add("die_" + i);
        if (key.equals("memory")) for (int i = 0; i < 12; i++) states.add("pair_" + i);
        if (key.equals("scratch")) for (int i = 0; i < 9; i++) states.add("filler_" + i);
        if (key.equals("voyage")) for (int i = 0; i < 4; i++) states.add("ship_" + i);
        require(models.keySet().containsAll(states), "Incomplete state models: " + key);
    }
    private static String roleFor(String key, int i) {
        return switch (key) { case "sicbo" -> i < 3 ? "die" : "cup"; case "mines", "scratch" -> "cell";
            case "pressdice" -> i == 0 ? "die" : i == 1 ? "turn" : i == 2 ? "crown" : "bank";
            case "memory" -> "card"; case "voyage" -> i < 16 ? "node" : i < 20 ? "ship" : i == 20 ? "storm" : "treasure";
            default -> ""; };
    }
    private static List<Point> points(JsonArray array) { List<Point> result = new ArrayList<>(); for (JsonElement v : array) result.add(point(v.getAsJsonArray())); return result; }
    private static Point point(JsonArray array) { require(array != null && array.size() == 3, "Invalid point"); return new Point(array.get(0).getAsDouble(), array.get(1).getAsDouble(), array.get(2).getAsDouble()); }
    private static int integer(JsonObject object, String name) { double v = number(object, name); require(v == Math.rint(v) && v >= Integer.MIN_VALUE && v <= Integer.MAX_VALUE, "Invalid integer"); return (int)v; }
    private static double number(JsonObject object, String name) { double v = object.get(name).getAsDouble(); require(Double.isFinite(v), "Non-finite value"); return v; }
    private static void require(boolean valid, String message) { if (!valid) throw new IllegalArgumentException(message); }
}
