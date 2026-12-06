package com.minevegascasino.plugin.machine;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Pure public-information render values and a serverless, exact callback ownership gate. */
public record ArcadeVisualFrame(long version, boolean terminal, List<Pose> slots) {
    public ArcadeVisualFrame { slots = List.copyOf(slots); }
    public record Pose(int index, String model, ArcadeModelCatalog.Point position, double scale, double yaw) {
        public Pose(int index, String model, ArcadeModelCatalog.Point position, double scale) { this(index, model, position, scale, 0); }
        public Pose { Objects.requireNonNull(position); if (!Double.isFinite(scale) || scale <= 0 || scale > 4 || !Double.isFinite(yaw)) throw new IllegalArgumentException("Invalid visual pose"); }
        public Pose at(ArcadeModelCatalog.Point point) { return new Pose(index, model, point, scale, yaw); }
    }
    /** Equality deliberately includes every slot UUID, not just a machine name or first entity. */
    public record Token(UUID machineToken, UUID roundId, long version, long generation, List<UUID> slotIds) {
        public Token { Objects.requireNonNull(machineToken); Objects.requireNonNull(roundId); slotIds = List.copyOf(slotIds); }
        public boolean permits(UUID liveMachineToken, UUID liveRoundId, long liveVersion, long liveGeneration, List<UUID> liveSlots) {
            return machineToken.equals(liveMachineToken) && roundId.equals(liveRoundId) && version == liveVersion
                && generation == liveGeneration && slotIds.equals(liveSlots);
        }
    }
}
