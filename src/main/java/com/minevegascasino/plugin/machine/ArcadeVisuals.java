package com.minevegascasino.plugin.machine;

import com.minevegascasino.plugin.games.arcade.core.ArcadeGame;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Pure projection of snapshot(-1). Never accepts a Game, seed, private board or RNG. */
public final class ArcadeVisuals {
    public static final double HIDDEN = 0.0001;
    private ArcadeVisuals() {}
    public static ArcadeVisualFrame project(ArcadeModelCatalog catalog, String kind, ArcadeGame.Snapshot snapshot, boolean funding) {
        ArcadeModelCatalog.Game game = catalog.game(kind);
        if (game == null) return new ArcadeVisualFrame(-1, false, List.of());
        ArcadeGame.Snapshot publicState = funding ? null : snapshot;
        Map<Integer, ArcadeGame.Cell> cells = new HashMap<>();
        if (publicState != null) for (ArcadeGame.Cell cell : publicState.cells()) {
            // Duplicate or out-of-range cells are never a license to expose a face.
            if (cell.index() >= 0 && cell.index() < 25) {
                if (cells.containsKey(cell.index())) cells.put(cell.index(), new ArcadeGame.Cell(cell.index(), "?", false, false));
                else cells.put(cell.index(), cell);
            }
        }
        List<ArcadeVisualFrame.Pose> poses = new ArrayList<>();
        int cardCount = publicState == null ? 16 : publicState.cells().size();
        if (cardCount < 8 || cardCount > 24 || cardCount % 2 != 0) cardCount = 16;
        List<ArcadeModelCatalog.Point> layout = game.memoryLayouts().get(cardCount);
        int length = value(publicState, "length", 8, 2, 16);
        int seats = publicState == null ? 0 : Math.min(4, publicState.scores().size());
        boolean terminal = publicState != null && publicState.over();
        int stormSeat = -1, treasureSeat = -1;
        for (int seat = 0; seat < seats; seat++) {
            if (value(publicState, "seat" + seat + "LastAction", -1, -1, 6) == ArcadeGame.Action.RISK.ordinal()
                && value(publicState, "seat" + seat + "LastDie", 0, 0, 6) == 1) stormSeat = seat;
            if (value(publicState, "seat" + seat + "Treasure", 0, 0, Integer.MAX_VALUE) > 0
                || value(publicState, "seat" + seat + "Locked", 0, 0, Integer.MAX_VALUE) > 0) treasureSeat = seat;
        }
        for (ArcadeModelCatalog.Slot slot : game.slots()) {
            String state = null;
            ArcadeModelCatalog.Point position = slot.position();
            double scale = slot.scale(), yaw = 0;
            int ordinal = slot.ordinal();
            ArcadeGame.Cell cell = cells.get(ordinal);
            switch (kind) {
                case "sicbo" -> {
                    if (slot.role().equals("die")) state = die(cell);
                    else if (slot.role().equals("cup")) { state = "cup"; if (terminal) { position = slot.finishedPosition(); scale = slot.finishedScale(); } }
                }
                case "mines" -> {
                    state = "covered";
                    if (visible(cell)) state = switch (cell.symbol()) { case "SAFE" -> "safe"; case "MINE" -> "mine"; case "GEM" -> "gem"; case "CASHED" -> "cashed"; default -> "covered"; };
                }
                case "scratch" -> {
                    state = "covered";
                    if (visible(cell)) {
                        String candidate = cell.symbol().toLowerCase(Locale.ROOT);
                        if ((candidate.startsWith("prize_") || candidate.startsWith("filler_")) && game.models().containsKey(candidate)) state = candidate;
                    }
                }
                case "pressdice" -> {
                    switch (slot.role()) {
                        case "die" -> state = die(cells.get(0));
                        case "turn" -> {
                            boolean bust = "die_1".equals(die(cells.get(0)));
                            state = bust ? "bust" : "turn";
                            scale = publicState == null ? HIDDEN : slot.visibleScale();
                            // Public turn and round indicators, not another random roll.
                            position = offset(position, Math.min(3, Math.max(0, publicState == null ? 0 : publicState.round()-1)) * 0.7, 0, 0);
                        }
                        case "crown" -> { state = "crown"; scale = terminal ? slot.visibleScale() : HIDDEN; }
                        case "bank" -> {
                            int score = publicState != null && ordinal < seats ? Math.max(0, publicState.scores().get(ordinal)) : 0;
                            state = score > 0 ? "bank" : "bank_empty";
                            scale = ordinal < seats ? slot.visibleScale() : HIDDEN;
                            if (score > 0) scale *= 1 + Math.min(50, score) / 100.0;
                        }
                        default -> { }
                    }
                }
                case "memory" -> {
                    state = "back";
                    scale = ordinal < cardCount ? slot.visibleScale() : HIDDEN;
                    if (ordinal < cardCount && layout != null) position = layout.get(ordinal);
                    if (visible(cell)) {
                        String candidate = cell.symbol().toLowerCase(Locale.ROOT);
                        // A matched flag is not authority for a hidden symbol.
                        if (candidate.startsWith("pair_") && game.models().containsKey(candidate)) {
                            state = candidate;
                            if (cell.matched()) position = offset(position, 0, 0.65, 0);
                        }
                    }
                }
                case "voyage" -> {
                    switch (slot.role()) {
                        case "node" -> {
                            scale = ordinal < length ? slot.visibleScale() * Math.min(1, 8.0 / length) : HIDDEN;
                            state = ordinal == length - 1 ? "node_finish" : ordinal == 0 ? "node_active" : "node";
                            position = pathPoint(game, (ordinal+1) / (double)length, 0, slot.position().y());
                        }
                        case "ship" -> {
                            state = "ship_" + ordinal; scale = ordinal < seats ? slot.visibleScale() : HIDDEN;
                            position = shipPoint(game, publicState, ordinal, length, slot.position().y());
                            yaw = pathYaw(game, value(publicState, "seat" + ordinal + "Progress", 0, 0, length) / (double)length);
                        }
                        case "storm" -> {
                            state = "storm"; scale = stormSeat >= 0 ? slot.visibleScale() : HIDDEN;
                            if (stormSeat >= 0) position = shipPoint(game, publicState, stormSeat, length, slot.position().y());
                        }
                        case "treasure" -> {
                            state = "treasure"; scale = treasureSeat >= 0 ? slot.visibleScale() : HIDDEN;
                            if (treasureSeat >= 0) position = shipPoint(game, publicState, treasureSeat, length, slot.position().y());
                        }
                        default -> { }
                    }
                }
                default -> { }
            }
            String model = state == null ? slot.initialModel() : game.model(state);
            if (model == null) model = slot.initialModel();
            poses.add(new ArcadeVisualFrame.Pose(slot.index(), model, position, scale, yaw));
        }
        return new ArcadeVisualFrame(publicState == null ? -1 : publicState.version(), terminal, poses);
    }
    private static boolean visible(ArcadeGame.Cell cell) { return cell != null && cell.revealed(); }
    private static String die(ArcadeGame.Cell cell) {
        return visible(cell) && cell.symbol().matches("[1-6]") ? "die_" + cell.symbol() : "die_0";
    }
    private static int value(ArcadeGame.Snapshot s, String name, int fallback, int min, int max) {
        if (s == null) return fallback; Long n = s.numbers().get(name);
        return n == null || n < min || n > max ? fallback : n.intValue();
    }
    private static ArcadeModelCatalog.Point shipPoint(ArcadeModelCatalog.Game game, ArcadeGame.Snapshot s, int seat, int length, double y) {
        int progress = value(s, "seat" + seat + "Progress", 0, 0, length);
        return pathPoint(game, progress / (double)length, game.shipLanes().isEmpty() ? 0 : game.shipLanes().get(seat), y);
    }
    /** Polyline interpolation uses measured arc length, including a tangent-normal lane offset. */
    public static ArcadeModelCatalog.Point pathPoint(ArcadeModelCatalog.Game game, double progress, double lane, double y) {
        List<ArcadeModelCatalog.Point> path = game.voyagePath();
        if (path.size() < 2) return new ArcadeModelCatalog.Point(8, y, 8);
        double total = 0;
        for (int i = 1; i < path.size(); i++) total += distance(path.get(i-1), path.get(i));
        double remaining = Math.max(0, Math.min(1, progress)) * total;
        for (int i = 1; i < path.size(); i++) {
            var a = path.get(i-1); var b = path.get(i); double length = distance(a, b);
            if (length <= 0) continue;
            if (remaining <= length || i == path.size()-1) {
                double t = Math.max(0, Math.min(1, remaining / length)), dx = b.x()-a.x(), dz = b.z()-a.z();
                return new ArcadeModelCatalog.Point(a.x()+dx*t-dz/length*lane, y, a.z()+dz*t+dx/length*lane);
            }
            remaining -= length;
        }
        return path.getLast();
    }
    public static double pathYaw(ArcadeModelCatalog.Game game, double progress) {
        List<ArcadeModelCatalog.Point> path = game.voyagePath(); double total = 0;
        for (int i = 1; i < path.size(); i++) total += distance(path.get(i-1), path.get(i));
        double remaining = Math.max(0, Math.min(1, progress)) * total;
        for (int i = 1; i < path.size(); i++) {
            var a = path.get(i-1); var b = path.get(i); double segment = distance(a,b);
            if (segment <= 0) continue;
            if (remaining <= segment || i == path.size()-1) return Math.toDegrees(Math.atan2(b.x()-a.x(), b.z()-a.z()));
            remaining -= segment;
        }
        return 0;
    }
    private static double distance(ArcadeModelCatalog.Point a, ArcadeModelCatalog.Point b) { return Math.hypot(b.x()-a.x(), b.z()-a.z()); }
    public static ArcadeModelCatalog.Point offset(ArcadeModelCatalog.Point p, double x, double y, double z) { return new ArcadeModelCatalog.Point(p.x()+x, p.y()+y, p.z()+z); }
    public static ArcadeVisualFrame interpolate(ArcadeVisualFrame from, ArcadeVisualFrame target, double fraction) {
        if (fraction >= 1 || from == null || from.slots().size() != target.slots().size()) return target;
        double t = Math.max(0, fraction); List<ArcadeVisualFrame.Pose> poses = new ArrayList<>();
        for (int i = 0; i < target.slots().size(); i++) {
            var a = from.slots().get(i); var b = target.slots().get(i);
            var p = new ArcadeModelCatalog.Point(a.position().x()+(b.position().x()-a.position().x())*t,
                a.position().y()+(b.position().y()-a.position().y())*t,
                a.position().z()+(b.position().z()-a.position().z())*t);
            // Never show a guessed die/card: target public face is the only face used.
            double delta = ((b.yaw()-a.yaw()+540)%360)-180;
            poses.add(new ArcadeVisualFrame.Pose(b.index(), b.model(), p, b.scale(), a.yaw()+delta*t));
        }
        return new ArcadeVisualFrame(target.version(), target.terminal(), poses);
    }
}
