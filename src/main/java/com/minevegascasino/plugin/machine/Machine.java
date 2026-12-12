package com.minevegascasino.plugin.machine;

import com.minevegascasino.plugin.i18n.Lang;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Supplier;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;

public final class Machine {
   public final Machine.Kind kind;
   public volatile String name;
   final MachineIndex.Bounds bounds;
   public final String worldName;
   public final int bx;
   public final int by;
   public final int bz;
   public final float yaw;
   public record Totals(long spins, double moneyIn, double moneyOut) {
      public double rtp() { return moneyIn <= 0 ? 0 : moneyOut / moneyIn; }
   }

   private final Object totalsLock = new Object();
   private volatile Totals totals = new Totals(0, 0, 0);

   public Totals totals() { return totals; }

   void restoreTotals(long spins, double in, double out) {
      totals = new Totals(spins, in, out);
   }

   /** Publish a complete round to other regions without locking the machine lifecycle. */
   public void recordRound(long wagered, long paid) {
      synchronized (totalsLock) {
         Totals old = totals;
         totals = new Totals(old.spins() + 1, old.moneyIn() + wagered, old.moneyOut() + paid);
      }
   }
   public final List<UUID> parts = new ArrayList<>();
   public final List<UUID> extras = new ArrayList<>();
   public final UUID[] reelIds = new UUID[3];
   public UUID leverId;
   public UUID lightsId;
   public UUID labelId;
   public volatile UUID hitId;
   public final double[] reelTurn = new double[3];
   public final int[] reelFace = new int[]{-1, -1, -1};
   public final int[] reelLevel = new int[]{-1, -1, -1};
   public int lightsLevel = -1;
   public int wheelStop;
   public int wheelFace = -1;
   public double wheelTurn = Double.NaN;
   public int plinkoRim = -1;
   public double rotorAngle;
   public final int[] bjCard = new int[16];
   public final int[] pkCard = new int[13];
   public volatile boolean busy;
   volatile ArcadeRig arcadeRig;
   private final UUID instanceId = UUID.randomUUID();
   private volatile UUID token = UUID.randomUUID();
   private volatile boolean retired;

   public UUID token() { return this.token; }

   public boolean retired() { return this.retired; }

   /** Serialize startup and repair with retirement, epoch changes and existing machine monitor owners. */
   public synchronized <T> T withLifecycleLock(Supplier<T> action) {
      return action.get();
   }

   public synchronized boolean retire() {
      if (this.retired) return false;
      this.retired = true;
      if (this.arcadeRig != null) this.arcadeRig.cancel();
      this.token = UUID.randomUUID();
      return true;
   }

   /** Invalidate captured views/tasks without making this registered instance unusable. */
   public synchronized void renewToken() {
      if (!this.retired) {
         if (this.arcadeRig != null) this.arcadeRig.cancel();
         this.token = UUID.randomUUID();
      }
   }

   public String instanceTag() { return "mvcasino-instance:" + this.instanceId; }

   public Machine(Machine.Kind var1, String var2, String var3, int var4, int var5, int var6, float var7) {
      this.kind = var1;
      this.name = var2;
      this.worldName = var3;
      this.bx = var4;
      this.by = var5;
      this.bz = var6;
      this.yaw = var7;
      this.bounds = MachineIndex.Bounds.of(this);
      Arrays.fill(this.bjCard, -2);
      Arrays.fill(this.pkCard, -2);
   }

   private volatile double payoutFactor = 1.0;
   private final java.util.Map<UUID, Double> playerFactors = new java.util.concurrent.ConcurrentHashMap<>();

   public double payoutFactor() { return this.payoutFactor; }

   public void payoutFactor(double factor) { this.payoutFactor = Payouts.validate(factor); }

   /** Per-player override; falls back to the machine-wide factor when unset. */
   public double payoutFactor(UUID player) {
      if (player == null) return this.payoutFactor;
      Double personal = this.playerFactors.get(player);
      return personal == null ? this.payoutFactor : personal;
   }

   public Double playerFactor(UUID player) {
      return player == null ? null : this.playerFactors.get(player);
   }

   public boolean playerFactor(UUID player, double factor) {
      if (player == null) return false;
      this.playerFactors.put(player, Payouts.validate(factor));
      return true;
   }

   public void clearPlayerFactor(UUID player) {
      if (player != null) this.playerFactors.remove(player);
   }

   /** Snapshot for persistence and GUI listing; never mutable outside this class. */
   public java.util.Map<UUID, Double> playerFactors() { return java.util.Map.copyOf(this.playerFactors); }

   /** Apply this machine's per-player factors to every other machine (sync-to-all). */
   public void copyPlayerFactorsTo(Machine target) {
      target.playerFactors.putAll(this.playerFactors);
   }

   public Location center(World var1) {
      return new Location(var1, this.bx + 0.5, this.by + 0.5, this.bz + 0.5, this.yaw, 0.0F);
   }

   public Location base(World var1) {
      return new Location(var1, this.bx + 0.5, this.by, this.bz + 0.5);
   }

   public Location at() {
      World var1 = Bukkit.getWorld(this.worldName);
      return var1 == null ? null : this.base(var1);
   }

   public double actualRtp() {
      return totals.rtp();
   }

   public String tag() {
      return "mvcasino:" + this.name;
   }

   public float hitWidth() {
      if (this.kind.arcade()) return 2.1F;
      return switch (this.kind) {
         case SLOT -> 1.9F;
         case DERBY, BLACKJACK, POKER -> 4.3F;
         case ROULETTE -> 2.4F;
         default -> 3.3F;
      };
   }

   public float hitHeight() {
      if (this.kind.arcade()) return 2.0F;
      // Wheel, plinko and slot bodies span three stacked blocks; derby and the card tables stand two.
      return switch (this.kind) {
         case SLOT, WHEEL, PLINKO -> 3.0F;
         default -> 2.8F;
      };
   }

   public double hitOffsetY() {
      return this.hitHeight() / 2.0;
   }

   public float hitCentreX() {
      // Model blocks span [anchor, anchor + columns]; base() already carries the +0.5 block centre.
      if (this.kind.arcade()) return 0.5F;
      return switch (this.kind) {
         case ROULETTE, BLACKJACK, POKER, WHEEL, PLINKO -> 0.5F;
         default -> 0.0F;
      };
   }

   public float hitCentreZ() {
      if (this.kind.arcade()) return 0.5F;
      return switch (this.kind) {
         case DERBY -> -1.5F;
         case ROULETTE, BLACKJACK, POKER, WHEEL, PLINKO -> 0.5F;
         default -> 0.0F;
      };
   }

   public enum Kind {
      SLOT,
      WHEEL,
      DERBY,
      PLINKO,
      ROULETTE,
      BLACKJACK,
      POKER,
      SICBO,
      MINES,
      SCRATCH,
      PRESSDICE,
      MEMORY,
      VOYAGE;

      public String key() {
         return this.name().toLowerCase(Locale.ROOT);
      }

      public String displayName() {
         return Lang.text("machine.kind." + this.key());
      }

      public static Machine.Kind of(String var0) {
         if (var0 == null) {
            return SLOT;
         }

         for (Machine.Kind var4 : values()) {
            if (var4.name().equalsIgnoreCase(var0)) {
               return var4;
            }
         }

         return SLOT;
      }

      public boolean arcade() {
         return switch (this) {
            case SICBO, MINES, SCRATCH, PRESSDICE, MEMORY, VOYAGE -> true;
            default -> false;
         };
      }

      public int columns() {
         if (this.arcade()) return 2;
         if (this == SLOT) {
            return 1;
         } else if (this != BLACKJACK && this != POKER) {
            return this == ROULETTE ? 2 : 3;
         } else {
            return 4;
         }
      }

      public int rows() {
         if (this.arcade()) return 2;
         return switch (this) {
            case DERBY -> 4;
            case ROULETTE, BLACKJACK -> 2;
            default -> 3;
         };
      }

      public int anchorColumn() {
         return this == SLOT || this == ROULETTE || this.arcade() ? 0 : 1;
      }

      public int anchorRow() {
         return switch (this) {
            case POKER -> 1;
            case DERBY -> 3;
            default -> 0;
         };
      }

      public int partCount() {
         return this.columns() * this.rows();
      }
   }
}
