package com.minevegascasino.plugin.machine;

import com.minevegascasino.plugin.games.arcade.core.ArcadeGame;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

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
        int stormSeat = kind.equals("voyage") ? markerSeat(publicState, true) : -1;
        int treasureSeat = kind.equals("voyage") ? markerSeat(publicState, false) : -1;
        for (ArcadeModelCatalog.Slot slot : game.slots()) {
            String state = null;
            ArcadeModelCatalog.Point position = slot.position();
            double scale = slot.scale(), yaw = 0;
            int ordinal = slot.ordinal();
            double seatScale = ordinal < seats ? slot.visibleScale() : HIDDEN;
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
                            position = offset(position, Math.clamp(publicState == null ? 0 : publicState.round()-1, 0, 3) * 0.7, 0, 0);
                        }
                        case "crown" -> { state = "crown"; scale = terminal ? slot.visibleScale() : HIDDEN; }
                        case "bank" -> {
                            int score = publicState != null && ordinal < seats ? Math.max(0, publicState.scores().get(ordinal)) : 0;
                            state = score > 0 ? "bank" : "bank_empty";
                            scale = seatScale;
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
                            state = "ship_" + ordinal; scale = seatScale;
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
            if (kind.equals("mines")) position = catalog.onSurface(position, model, scale);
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
    private static int markerSeat(ArcadeGame.Snapshot state, boolean storm) {
        int selected = -1;
        for (int seat = 0; state != null && seat < Math.min(4, state.scores().size()); seat++) {
            String prefix = "seat" + seat;
            if (storm ? value(state, prefix + "LastAction", -1, -1, 6) == ArcadeGame.Action.RISK.ordinal()
                && value(state, prefix + "LastDie", 0, 0, 6) == 1
                : value(state, prefix + "Treasure", 0, 0, Integer.MAX_VALUE) > 0
                    || value(state, prefix + "Locked", 0, 0, Integer.MAX_VALUE) > 0) selected = seat;
        }
        return selected;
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
        double remaining = Math.clamp(progress, 0, 1) * total;
        for (int i = 1; i < path.size(); i++) {
            var a = path.get(i-1); var b = path.get(i); double length = distance(a, b);
            if (length <= 0) continue;
            if (remaining <= length || i == path.size()-1) {
                double t = Math.clamp(remaining / length, 0, 1), dx = b.x()-a.x(), dz = b.z()-a.z();
                return new ArcadeModelCatalog.Point(a.x()+dx*t-dz/length*lane, y, a.z()+dz*t+dx/length*lane);
            }
            remaining -= length;
        }
        return path.getLast();
    }
    public static double pathYaw(ArcadeModelCatalog.Game game, double progress) {
        List<ArcadeModelCatalog.Point> path = game.voyagePath(); double total = 0;
        for (int i = 1; i < path.size(); i++) total += distance(path.get(i-1), path.get(i));
        double remaining = Math.clamp(progress, 0, 1) * total;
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

    /**
     * Samples the same deterministic animation used in-world. Supply consecutive public spectator
     * snapshots (or null for an absent snapshot) and a fraction in [0, 1]. At 1 the result is
     * exactly project(catalog, kind, after, false). All frames use only the target's model IDs.
     */
    public static ArcadeVisualFrame motionFrame(ArcadeModelCatalog catalog, String kind,
            ArcadeGame.Snapshot before, ArcadeGame.Snapshot after, double fraction) {
        var from = before == null ? null : project(catalog, kind, before, false);
        return motion(catalog.game(kind), kind, before, after, from, project(catalog, kind, after, false)).at(fraction);
    }

    static Motion motion(ArcadeModelCatalog.Game game, String kind, ArcadeGame.Snapshot before,
            ArcadeGame.Snapshot after, ArcadeVisualFrame from, ArcadeVisualFrame target) {
        boolean roll = false;
        if (game != null && kind.equals("pressdice") && after != null
                && !game.model("die_0").equals(target.slots().getFirst().model())) {
            int rolls = value(after, "rolls", 0, 0, Integer.MAX_VALUE);
            int seat = value(after, "lastRollSeat", -1, -1, 3);
            // A bank leaves the previous die in place; a repeated point can still be a new roll.
            roll = from == null || !Objects.equals(from.slots().getFirst().model(), target.slots().getFirst().model())
                || rolls > value(before, "rolls", 0, 0, Integer.MAX_VALUE)
                || seat != value(before, "lastRollSeat", -1, -1, 3);
            // An auto-bank at the roll limit clears the public roll counter on the same move.
            if (!roll && before != null && seat >= 0 && seat < before.scores().size() && seat < after.scores().size()) {
                int points = value(before, "turnScore", 0, 0, Integer.MAX_VALUE);
                roll = rolls == 0 && (long)after.scores().get(seat) - before.scores().get(seat) > points;
            }
        }
        boolean stormPulse = kind.equals("voyage") && before != null && after != null
            && after.turn() > before.turn() && markerSeat(after, true) >= 0;
        return new Motion(game, kind, before, after, from, target, roll, stormPulse);
    }

    record Motion(ArcadeModelCatalog.Game game, String kind, ArcadeGame.Snapshot before,
                  ArcadeGame.Snapshot after, ArcadeVisualFrame from, ArcadeVisualFrame target,
                  boolean roll, boolean stormPulse) {
        boolean active() {
            if (game == null || after == null || target.slots().isEmpty()) return false;
            if (kind.equals("sicbo")) return target.terminal() && (from == null || !from.terminal());
            return roll || stormPulse || (before != null && from != null && !from.slots().equals(target.slots()));
        }

        ArcadeVisualFrame at(double fraction) {
            if (!active() || !Double.isFinite(fraction) || fraction >= 1) return target;
            double t = Math.max(0, fraction), eased = ease(t);
            List<ArcadeVisualFrame.Pose> poses = new ArrayList<>(target.slots().size());
            for (ArcadeModelCatalog.Slot slot : game.slots()) {
                var b = target.slots().get(slot.index());
                var a = from == null ? b : from.slots().get(slot.index());
                var pose = b;
                if (b.scale() > HIDDEN) {
                    pose = switch (kind) {
                        case "sicbo" -> slot.role().equals("cup") ? cup(slot, b, t) : dice(b, t, slot.ordinal(), true);
                        case "pressdice" -> slot.role().equals("die") ? (roll ? dice(b, t, 0, false) : b)
                            : !a.equals(b) ? rise(tween(a, b, eased), t, slot.role().equals("crown") ? 1.2 : .6, .12, 0) : b;
                        case "mines", "scratch" -> {
                            if (Objects.equals(a.model(), b.model())) yield b;
                            yield kind.equals("mines") ? rise(b, t, 2.0, 0, 10) : scratch(b, t);
                        }
                        case "memory" -> memory(a, b, t, eased);
                        case "voyage" -> voyage(slot, a, b, t, eased);
                        default -> b;
                    };
                }
                poses.add(pose);
            }
            return new ArcadeVisualFrame(target.version(), target.terminal(), poses);
        }

        private ArcadeVisualFrame.Pose voyage(ArcadeModelCatalog.Slot slot, ArcadeVisualFrame.Pose a,
                ArcadeVisualFrame.Pose b, double t, double eased) {
            return switch (slot.role()) {
                case "ship" -> sail(a, b, slot.ordinal(), t, eased);
                case "storm", "treasure" -> {
                    boolean storm = slot.role().equals("storm");
                    int seat = markerSeat(after, storm);
                    if (seat < 0 || (a.equals(b) && !(storm && stormPulse))) yield b;
                    var ship = target.slots().get(16 + seat); // Four fixed ship slots follow the 16 route nodes.
                    var moving = sail(ship, ship, seat, t, eased);
                    double pulse = Math.sin(Math.PI*t);
                    yield pose(b, new ArcadeModelCatalog.Point(moving.position().x(), b.position().y() + pulse*1.4,
                        moving.position().z()), b.scale() * (a.scale() <= HIDDEN ? .65 + .35*eased + .25*pulse : 1 + .2*pulse),
                        b.yaw() + (storm ? -28 : 20)*pulse);
                }
                default -> a.equals(b) ? b : tween(a, b, eased);
            };
        }

        private ArcadeVisualFrame.Pose sail(ArcadeVisualFrame.Pose a, ArcadeVisualFrame.Pose b, int seat,
                double t, double eased) {
            int length = value(after, "length", 8, 2, 16);
            int oldLength = value(before, "length", 8, 2, 16);
            String key = "seat" + seat + "Progress";
            double start = value(before, key, 0, 0, oldLength) / (double)oldLength;
            double end = value(after, key, 0, 0, length) / (double)length;
            if (start == end) return a.equals(b) ? b : tween(a, b, eased);
            double progress = mix(start, end, eased), lane = game.shipLanes().get(seat);
            double wave = Math.sin(Math.PI*t);
            // Average the tangent near bends so a lane offset does not jump from one side of a corner to the other.
            double radius = .04*wave;
            var head = pathPoint(game, progress + radius, 0, b.position().y());
            var tail = pathPoint(game, progress - radius, 0, b.position().y());
            double yaw = head.equals(tail) ? pathYaw(game, progress)
                : Math.toDegrees(Math.atan2(head.x()-tail.x(), head.z()-tail.z()));
            var center = pathPoint(game, progress, 0, b.position().y());
            var p = offset(center, -Math.cos(Math.toRadians(yaw))*lane, .85*wave, Math.sin(Math.toRadians(yaw))*lane);
            return pose(b, t == 0 ? pathPoint(game, start, lane, b.position().y()) : p, b.scale(), yaw);
        }
    }

    private static ArcadeVisualFrame.Pose cup(ArcadeModelCatalog.Slot slot, ArcadeVisualFrame.Pose b, double t) {
        // Open from the table center, lift clear of the already-public dice, then sweep to the dock.
        double slide = ease(Math.clamp((t-.2)/.8, 0, 1));
        var p = pointBetween(slot.position(), b.position(), slide);
        double lift = 8.0*ease(Math.min(t/.22, 1))*(1-slide) + 2.8*Math.sin(Math.PI*t);
        return pose(b, offset(p, 0, lift, 0), mix(slot.scale(), b.scale(), slide), -26*Math.sin(Math.PI*t));
    }

    private static ArcadeVisualFrame.Pose dice(ArcadeVisualFrame.Pose b, double t, int die, boolean underCup) {
        if (t == 0) return b;
        double direction = die % 2 == 0 ? 1 : -1;
        double arc = Math.sin(Math.PI*t);
        double hop = Math.sin(Math.PI*Math.min(t/.68, 1));
        double bounce = Math.max(0, Math.sin(Math.PI*(t-.68)/.32));
        double lift = underCup ? .9*arc : 2.9*hop + .65*bounce;
        double yaw = b.yaw() + direction * (underCup ? 58*arc : 360*(1-Math.pow(1-t, 1.35)));
        return pose(b, offset(b.position(), direction*arc*(underCup ? .55 : 1.55), lift, .8*arc*Math.cos(Math.PI*t)), b.scale(), yaw);
    }

    private static ArcadeVisualFrame.Pose scratch(ArcadeVisualFrame.Pose b, double t) {
        double sweep = Math.sin(Math.PI*t);
        return pose(b, offset(b.position(), .9*sweep*Math.cos(3*Math.PI*t), .65*sweep, .25*sweep),
            b.scale()*(1-.27*sweep), b.yaw() + 10*sweep*Math.cos(3*Math.PI*t));
    }

    private static ArcadeVisualFrame.Pose memory(ArcadeVisualFrame.Pose a, ArcadeVisualFrame.Pose b, double t, double eased) {
        if (a.equals(b)) return b;
        var base = tween(a, b, eased);
        if (Objects.equals(a.model(), b.model())) return rise(base, t, .65, 0, 0);
        double fold = Math.pow(Math.sin(Math.PI*t), 2), direction = b.index() % 2 == 0 ? 1 : -1;
        // Single display: suggest an edge-on flip with a pinch and yaw, without restoring the old face.
        return pose(b, offset(base.position(), 0, 1.3*fold, 0), base.scale()*(1-.8*fold), base.yaw() + direction*78*fold);
    }

    private static ArcadeVisualFrame.Pose rise(ArcadeVisualFrame.Pose b, double t, double lift, double grow, double twist) {
        double arc = Math.sin(Math.PI*t);
        return pose(b, offset(b.position(), 0, lift*arc, 0), b.scale()*(1+grow*arc), b.yaw() + twist*arc);
    }

    private static ArcadeVisualFrame.Pose tween(ArcadeVisualFrame.Pose a, ArcadeVisualFrame.Pose b, double t) {
        if (a.equals(b) || a.scale() <= HIDDEN) return b;
        double delta = ((b.yaw()-a.yaw()+540)%360)-180;
        return pose(b, pointBetween(a.position(), b.position(), t), mix(a.scale(), b.scale(), t), a.yaw()+delta*t);
    }

    private static ArcadeVisualFrame.Pose pose(ArcadeVisualFrame.Pose b, ArcadeModelCatalog.Point p, double scale, double yaw) {
        return new ArcadeVisualFrame.Pose(b.index(), b.model(), p, scale, yaw);
    }

    private static ArcadeModelCatalog.Point pointBetween(ArcadeModelCatalog.Point a, ArcadeModelCatalog.Point b, double t) {
        return new ArcadeModelCatalog.Point(mix(a.x(), b.x(), t), mix(a.y(), b.y(), t), mix(a.z(), b.z(), t));
    }

    private static double mix(double a, double b, double t) { return a + (b-a)*t; }
    private static double ease(double t) { return t*t*(3-2*t); }
}
