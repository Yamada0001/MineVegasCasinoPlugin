package com.minevegascasino.plugin.machine;

import com.minevegascasino.plugin.MineVegasCasinoPlugin;
import com.minevegascasino.plugin.games.arcade.ArcadeVisualSettings;
import com.minevegascasino.plugin.games.arcade.core.ArcadeGame;
import com.minevegascasino.plugin.util.Sched;
import java.util.List;
import java.util.Objects;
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
    private static final int MOTION_STEPS = 6, STEP_TICKS = 2;
    private final MineVegasCasinoPlugin plugin;
    private final MachineManager manager;
    private final MachineRef ref;
    private final ArcadeModelCatalog catalog;
    private final String kind;
    private final Applied[] applied;
    private long generation = GENERATIONS.incrementAndGet();
    private UUID visualRound = IDLE;
    private long version = -1;
    private boolean retired;
    private boolean retained;
    private long writeSequence;
    private ArcadeVisualFrame frame;
    private ArcadeGame.Snapshot publicState;
    private ArcadeVisuals.Motion motion;
    private int motionStep;
    private Sched.Handle job = Sched.NONE;
    private Sched.Handle resetJob = Sched.NONE;

    ArcadeRig(MineVegasCasinoPlugin plugin, MachineManager manager, Machine machine, ArcadeModelCatalog catalog) {
        this.plugin = plugin; this.manager = manager; this.ref = MachineRef.capture(machine); this.catalog = catalog;
        this.kind = machine.kind.key(); this.applied = new Applied[ArcadeModelCatalog.extraCount(this.kind)];
        this.frame = ArcadeVisuals.project(catalog, this.kind, null, false);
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
        ArcadeGame.Snapshot state = funding ? null : snapshot;
        ArcadeVisualFrame next = ArcadeVisuals.project(this.catalog, this.kind, state, false);
        boolean sameRound = roundId.equals(this.visualRound);
        if (sameRound && next.equals(this.frame)) return;
        ArcadeVisualFrame previous = sameRound ? this.frame : null;
        ArcadeVisuals.Motion nextMotion = ArcadeVisuals.motion(this.catalog.game(this.kind), this.kind,
            sameRound ? this.publicState : null, state, previous, next);
        ArcadeVisualSettings options = settings(this.plugin);
        boolean animate = options.models() && options.animations() && (next.terminal() ? resultSteps(options) : MOTION_STEPS) >= 2;
        // A version-only update (e.g. a pending Voyage choice) must rebind the epoch, not cut a sailing animation short.
        boolean active = animate && nextMotion.active();
        boolean resume = animate && sameRound && !next.terminal() && !active
            && this.motion != null && this.job != Sched.NONE && previous.slots().equals(next.slots());
        ArcadeVisuals.Motion selected = resume ? this.motion : active ? nextMotion : null;
        int step = resume ? this.motionStep : 0;
        this.stopJob(); this.generation = GENERATIONS.incrementAndGet(); this.retained = false;
        this.visualRound = roundId; this.version = next.version(); this.frame = next; this.publicState = state;
        this.motion = selected; this.motionStep = step;
        ArcadeVisualFrame.Token token = this.token();
        this.write(token, selected == null ? next : this.motionFrame(step, next.terminal() ? resultSteps(options) : MOTION_STEPS));
        // Terminal motion is re-bound in finish, after arming the independent result reset.
        if (selected != null && !next.terminal()) this.animate(token, MOTION_STEPS);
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
        ArcadeVisualSettings options = settings(this.plugin);
        int steps = resultSteps(options);
        boolean animate = this.motion != null && steps >= 2 && options.models() && options.animations();
        // Rebind terminal entity-owner writes to the retention epoch, too.
        this.write(token, animate ? this.motionFrame(0, steps) : this.frame);
        if (animate) this.animate(token, steps);
        else this.motion = null;
    }
    private static int resultSteps(ArcadeVisualSettings options) {
        // Leave room for the final entity-owner update and its interpolation before reset.
        return Math.min(MOTION_STEPS, Math.max(0, (options.resultDisplayTicks() - STEP_TICKS - 1) / STEP_TICKS));
    }
    private void resetLater(ArcadeVisualFrame.Token token, int ticks) {
        if (ticks <= 0) { this.idle(); return; }
        this.resetJob = Sched.laterAt(this.plugin, this.ref.machine().at(), () -> this.guarded(token, () -> {
            this.resetJob = Sched.NONE; // A running one-shot is no longer pending work.
            if (this.retained) this.idle();
        }), ticks);
        if (this.resetJob == Sched.NONE) this.idle();
    }
    synchronized void cancel() {
        this.retired = true; this.generation = GENERATIONS.incrementAndGet(); this.stopJob(); this.visualRound = IDLE;
    }
    private void idle() {
        this.stopJob(); this.generation = GENERATIONS.incrementAndGet(); this.visualRound = IDLE; this.version = -1; this.retained = false;
        this.publicState = null; this.motion = null; this.motionStep = 0;
        this.frame = ArcadeVisuals.project(this.catalog, this.kind, null, false);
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
    private ArcadeVisualFrame motionFrame(int step, int steps) {
        if (step >= steps) return this.frame;
        ArcadeVisualFrame sample = this.motion.at(step / (double)steps);
        return sample.version() == this.version ? sample : new ArcadeVisualFrame(this.version, sample.terminal(), sample.slots());
    }
    private void animate(ArcadeVisualFrame.Token token, int steps) {
        // One outstanding, finite callback; it has no ensure/spawn or core-game access.
        this.job = Sched.laterAt(this.plugin, this.ref.machine().at(), () -> this.guarded(token, () -> {
            this.job = Sched.NONE;
            ArcadeVisualSettings options = settings(this.plugin);
            this.motionStep = options.models() && options.animations() ? this.motionStep + 1 : steps;
            this.write(token, this.motionFrame(this.motionStep, steps));
            if (this.motionStep < steps) this.animate(token, steps);
            else this.motion = null;
        }), STEP_TICKS);
        if (this.job == Sched.NONE) {
            this.motion = null;
            this.write(token, this.frame);
        }
    }
    private record Applied(UUID id, String model, double scale, double yaw, ArcadeModelCatalog.Point position, int duration) {
        boolean sameTransform(Applied other) {
            return other != null && this.duration == other.duration && this.scale == other.scale
                && this.yaw == other.yaw && this.position.equals(other.position);
        }
    }
    private void write(ArcadeVisualFrame.Token token, ArcadeVisualFrame target) {
        if (!this.current(token)) return;
        ArcadeVisualSettings options = settings(this.plugin);
        boolean models = options.models();
        int duration = models && options.animations() ? STEP_TICKS : 0;
        long sequence = ++this.writeSequence;
        for (ArcadeVisualFrame.Pose pose : target.slots()) {
            int slot = pose.index();
            if (slot < 0 || slot >= token.slotIds().size() || slot >= this.applied.length) continue;
            UUID id = token.slotIds().get(slot);
            Applied desired = new Applied(id, models ? pose.model() : null, models ? pose.scale() : ArcadeVisuals.HIDDEN,
                pose.yaw(), pose.position(), duration);
            if (desired.equals(this.applied[slot])) continue;
            Entity entity = Bukkit.getEntity(id);
            if (!(entity instanceof ItemDisplay display)) continue;
            Sched.player(this.plugin, display, () -> this.guarded(token, () -> {
                // Check the entire epoch and UUID on the owner before reading or applying the cache.
                if (sequence != this.writeSequence || !display.isValid() || !display.getUniqueId().equals(id)
                    || !display.getScoreboardTags().contains(this.ref.machine().instanceTag())) return;
                Applied previous = this.applied[slot];
                if (previous != null && !id.equals(previous.id())) previous = null;
                try {
                    boolean transform = !desired.sameTransform(previous);
                    if (transform) {
                        display.setInterpolationDelay(0); display.setInterpolationDuration(duration);
                    }
                    if (previous == null || !Objects.equals(previous.model(), desired.model())) {
                        display.setItemStack(desired.model() == null ? new ItemStack(Material.PAPER) : Rig.model(desired.model()));
                    }
                    if (transform) display.setTransformation(poseTransform(this.ref.machine().yaw, pose, models));
                    this.applied[slot] = desired;
                } catch (RuntimeException ex) {
                    this.applied[slot] = null; // A partial entity write cannot authorize a subsequent skip.
                    this.log(ex);
                }
            }));
        }
    }
    private void log(RuntimeException ex) {
        this.plugin.getLogger().log(Level.WARNING, "Arcade visual update failed: " + this.ref.machine().name, ex);
    }
}
