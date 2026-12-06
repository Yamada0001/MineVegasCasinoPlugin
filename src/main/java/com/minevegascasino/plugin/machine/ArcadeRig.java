package com.minevegascasino.plugin.machine;

import com.minevegascasino.plugin.MineVegasCasinoPlugin;
import com.minevegascasino.plugin.games.arcade.ArcadeVisualSettings;
import com.minevegascasino.plugin.games.arcade.core.ArcadeGame;
import com.minevegascasino.plugin.util.Sched;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** One machine's bounded visual lifetime, independent of table.round and payment lifetime. */
public final class ArcadeRig {
    private static final UUID IDLE = new UUID(0, 0);
    private static final AtomicLong GENERATIONS = new AtomicLong();
    private final MineVegasCasinoPlugin plugin;
    private final MachineManager manager;
    private final MachineRef ref;
    private final ArcadeModelCatalog catalog;
    private long generation = GENERATIONS.incrementAndGet();
    private UUID visualRound = IDLE;
    private long version = -1;
    private boolean retired;
    private boolean retained;
    private long writeSequence;
    private ArcadeVisualFrame frame;
    private Sched.Handle job = Sched.NONE;
    private Sched.Handle resetJob = Sched.NONE;

    ArcadeRig(MineVegasCasinoPlugin plugin, MachineManager manager, Machine machine, ArcadeModelCatalog catalog) {
        this.plugin = plugin; this.manager = manager; this.ref = MachineRef.capture(machine); this.catalog = catalog;
        this.frame = ArcadeVisuals.project(catalog, machine.kind.key(), null, false);
    }
    public static ArcadeVisualSettings settings(MineVegasCasinoPlugin plugin) {
        return plugin.arcade() == null ? ArcadeVisualSettings.defaults() : plugin.arcade().visualSettings();
    }
    public static ArcadeModelCatalog.Point translation(int turns, ArcadeModelCatalog.Point global) {
        return rotate(turns, (global.x()-8)/16, global.y()/16, (global.z()-8)/16);
    }
    public static ArcadeModelCatalog.Point bodyTranslation(int turns, int index) {
        int row = index / 2;
        return rotate(turns, index % 2, 0.5, row);
    }
    private static ArcadeModelCatalog.Point rotate(int turns, double x, double y, double z) {
        return switch (Math.floorMod(turns, 4)) { case 1 -> new ArcadeModelCatalog.Point(-z, y, x);
            case 2 -> new ArcadeModelCatalog.Point(-x, y, -z); case 3 -> new ArcadeModelCatalog.Point(z, y, -x);
            default -> new ArcadeModelCatalog.Point(x, y, z); };
    }
    static Transformation bodyTransform(float yaw, int index) {
        int turns = Rig.turns(yaw); var p = bodyTranslation(turns, index);
        return transform(turns, p, 1, 0);
    }
    static Transformation poseTransform(float yaw, ArcadeVisualFrame.Pose pose, boolean models) {
        int turns = Rig.turns(yaw); var p = translation(turns, pose.position());
        return transform(turns, p, models ? pose.scale() : ArcadeVisuals.HIDDEN, pose.yaw());
    }
    private static Transformation transform(int turns, ArcadeModelCatalog.Point p, double scale, double yaw) {
        // Match Rig.part: compensate item_display's client-side Y180 after the local pose.
        Quaternionf rotation = Rig.facing(turns).rotateY((float)Math.toRadians(yaw)).mul(Rig.R180);
        return new Transformation(new Vector3f((float)p.x(), (float)p.y(), (float)p.z()), rotation,
            new Vector3f((float)scale), new Quaternionf());
    }
    synchronized boolean usable() { return !this.retired && this.ref.isCurrent(this.manager); }
    synchronized void initialize() { this.write(this.token(), this.frame); }
    synchronized void sync(UUID roundId, ArcadeGame.Snapshot snapshot, boolean funding) {
        if (this.retired || !this.ref.isCurrent(this.manager)) return;
        ArcadeVisualFrame next = ArcadeVisuals.project(this.catalog, this.ref.machine().kind.key(), snapshot, funding);
        if (roundId.equals(this.visualRound) && next.equals(this.frame)) return;
        ArcadeVisualFrame previous = roundId.equals(this.visualRound) ? this.frame : null;
        this.stopJob(); this.generation = GENERATIONS.incrementAndGet(); this.retained = false;
        this.visualRound = roundId; this.version = next.version(); this.frame = next;
        ArcadeVisualFrame.Token token = this.token();
        ArcadeVisualSettings options = settings(this.plugin);
        boolean animate = !next.terminal() && previous != null && options.models() && options.animations();
        // Public models update immediately; non-terminal motion starts at the old pose,
        // not at the destination followed by a backwards jump on the next tick.
        this.write(token, startFrame(previous, next, animate));
        if (animate) this.animate(token, previous, next, 1);
    }
    public static ArcadeVisualFrame startFrame(ArcadeVisualFrame previous, ArcadeVisualFrame target, boolean animate) {
        if (!animate || target.terminal() || previous == null) return target;
        return ArcadeVisuals.interpolate(previous, target, 0);
    }

    synchronized void finish(UUID roundId, boolean cancelled) {
        if (this.retired || !roundId.equals(this.visualRound) || !this.ref.isCurrent(this.manager)) return;
        this.stopJob(); this.generation = GENERATIONS.incrementAndGet();
        if (cancelled || !this.frame.terminal()) { this.idle(); return; }
        this.retained = true;
        int ticks = Math.clamp(settings(this.plugin).resultDisplayTicks(), 0, 200);
        if (ticks == 0) { this.idle(); return; }
        ArcadeVisualFrame.Token token = this.token();
        // Arm cleanup before any entity lookup/write or optional animation can fail.
        // Cosmetic failures must not turn a bounded result display into permanent state.
        this.resetLater(token, ticks);
        if (!this.current(token)) return;
        // Rebind terminal entity-owner writes to the retention epoch, too.
        this.write(token, this.frame);
        ArcadeVisualSettings options = settings(this.plugin);
        int steps = Math.min(5, ticks / 2);
        if (steps > 0 && options.models() && options.animations()
            && (this.ref.machine().kind == Machine.Kind.SICBO || this.ref.machine().kind == Machine.Kind.PRESSDICE)) {
            this.settle(token, this.frame, 1, steps);
        }
    }
    private void resetLater(ArcadeVisualFrame.Token token, int ticks) {
        if (ticks <= 0) { this.idle(); return; }
        this.resetJob = Sched.laterAt(this.plugin, this.ref.machine().at(), () -> this.guarded(token, () -> {
            this.resetJob = Sched.NONE; // A running one-shot is no longer pending work.
            if (this.retained) this.idle();
        }), ticks);
        if (this.resetJob == Sched.NONE) this.idle();
    }
    private void settle(ArcadeVisualFrame.Token token, ArcadeVisualFrame terminal, int step, int steps) {
        this.job = Sched.laterAt(this.plugin, this.ref.machine().at(), () -> this.guarded(token, () -> {
            this.job = Sched.NONE;
            // A public-face-only bounce at the parked cup; no invented rolls or payment delay.
            List<ArcadeVisualFrame.Pose> poses = new ArrayList<>(terminal.slots());
            if (step < steps) {
                double lift = Math.sin(Math.PI * step / steps);
                int dice = this.ref.machine().kind == Machine.Kind.SICBO ? 3 : 1;
                for (int i = 0; i < Math.min(dice, poses.size()); i++) {
                    var p = poses.get(i); poses.set(i, p.at(ArcadeVisuals.offset(p.position(), 0, lift*.6, 0)));
                }
                if (this.ref.machine().kind == Machine.Kind.SICBO && poses.size() > 3) {
                    var cup = poses.get(3); poses.set(3, cup.at(ArcadeVisuals.offset(cup.position(), 0, lift*2.5, 0)));
                }
            }
            this.write(token, new ArcadeVisualFrame(terminal.version(), true, poses));
            if (step < steps) this.settle(token, terminal, step+1, steps);
        }), 2);
    }
    synchronized void cancel() {
        this.retired = true; this.generation = GENERATIONS.incrementAndGet(); this.stopJob(); this.visualRound = IDLE;
    }
    private void idle() {
        this.stopJob(); this.generation = GENERATIONS.incrementAndGet(); this.visualRound = IDLE; this.version = -1; this.retained = false;
        this.frame = ArcadeVisuals.project(this.catalog, this.ref.machine().kind.key(), null, false);
        this.write(this.token(), this.frame);
    }
    private void stopMotion() { Sched.cancel(this.job); this.job = Sched.NONE; }
    private void stopJob() {
        this.stopMotion(); Sched.cancel(this.resetJob); this.resetJob = Sched.NONE;
    }
    private ArcadeVisualFrame.Token token() {
        return new ArcadeVisualFrame.Token(this.ref.token(), this.visualRound, this.version, this.generation, List.copyOf(this.ref.machine().extras));
    }
    private boolean current(ArcadeVisualFrame.Token token) {
        return !this.retired && this.ref.isCurrent(this.manager) && this.ref.machine().arcadeRig == this
            && token.permits(this.ref.machine().token(), this.visualRound, this.version, this.generation, this.ref.machine().extras);
    }
    private synchronized void guarded(ArcadeVisualFrame.Token token, Runnable action) {
        if (!this.current(token)) return;
        try { action.run(); } catch (RuntimeException ex) { this.log(ex); this.stopMotion(); }
    }
    private void animate(ArcadeVisualFrame.Token token, ArcadeVisualFrame from, ArcadeVisualFrame target, int step) {
        // One outstanding, finite callback; it has no ensure/spawn or core-game access.
        this.job = Sched.laterAt(this.plugin, this.ref.machine().at(), () -> this.guarded(token, () -> {
            this.job = Sched.NONE;
            double fraction = step / 5.0;
            ArcadeVisualFrame tween = ArcadeVisuals.interpolate(from, target, fraction);
            if (step < 5 && (this.ref.machine().kind == Machine.Kind.SICBO || this.ref.machine().kind == Machine.Kind.PRESSDICE)) {
                List<ArcadeVisualFrame.Pose> poses = new ArrayList<>(tween.slots());
                int dice = this.ref.machine().kind == Machine.Kind.SICBO ? 3 : 1;
                for (int i = 0; i < Math.min(dice, poses.size()); i++) {
                    var p = poses.get(i); poses.set(i, p.at(ArcadeVisuals.offset(p.position(), 0, Math.sin(Math.PI*fraction)*0.5, 0)));
                }
                tween = new ArcadeVisualFrame(tween.version(), tween.terminal(), poses);
            }
            this.write(token, tween);
            if (step < 5) this.animate(token, from, target, step+1); else this.job = Sched.NONE;
        }), 2);
    }
    private void write(ArcadeVisualFrame.Token token, ArcadeVisualFrame target) {
        if (!this.current(token)) return;
        ArcadeVisualSettings options = settings(this.plugin);
        boolean models = options.models();
        boolean interpolate = models && options.animations();
        long sequence = ++this.writeSequence;
        for (ArcadeVisualFrame.Pose pose : target.slots()) {
            if (pose.index() < 0 || pose.index() >= token.slotIds().size()) continue;
            UUID id = token.slotIds().get(pose.index()); Entity entity = Bukkit.getEntity(id);
            if (!(entity instanceof ItemDisplay display)) continue;
            Sched.player(this.plugin, display, () -> this.guarded(token, () -> {
                // Entity-owner callbacks recheck the entire epoch and their exact captured UUID.
                if (sequence != this.writeSequence || !display.isValid() || !display.getUniqueId().equals(id)
                    || !display.getScoreboardTags().contains(this.ref.machine().instanceTag())) return;
                try {
                    display.setInterpolationDelay(0); display.setInterpolationDuration(interpolate ? 2 : 0);
                    display.setItemStack(models && pose.model() != null ? Rig.model(pose.model()) : new ItemStack(Material.PAPER));
                    display.setTransformation(poseTransform(this.ref.machine().yaw, pose, models));
                } catch (RuntimeException ex) { this.log(ex); }
            }));
        }
    }
    private void log(RuntimeException ex) {
        this.plugin.getLogger().log(Level.WARNING, "Arcade visual update failed: " + this.ref.machine().name, ex);
    }
}
