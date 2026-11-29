package com.minevegascasino.plugin;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;

public final class Machine {
   public final Machine.Kind kind;
   public final String name;
   public final String worldName;
   public final int bx;
   public final int by;
   public final int bz;
   public final float yaw;
   public long spins;
   public double moneyIn;
   public double moneyOut;
   public final List<UUID> parts = new ArrayList<>();
   public final List<UUID> extras = new ArrayList<>();
   public final UUID[] reelIds = new UUID[3];
   public UUID leverId;
   public UUID lightsId;
   public UUID labelId;
   public UUID hitId;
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
   public boolean busy;

   public Machine(Machine.Kind var1, String var2, String var3, int var4, int var5, int var6, float var7) {
      this.kind = var1;
      this.name = var2;
      this.worldName = var3;
      this.bx = var4;
      this.by = var5;
      this.bz = var6;
      this.yaw = var7;
      Arrays.fill(this.bjCard, -2);
      Arrays.fill(this.pkCard, -2);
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
      return this.moneyIn <= 0.0 ? 0.0 : this.moneyOut / this.moneyIn;
   }

   public String tag() {
      return "mvcasino:" + this.name;
   }

   public float hitWidth() {
      return switch (this.kind) {
         case SLOT -> 1.7F;
         default -> 3.3F;
         case DERBY, BLACKJACK, POKER -> 4.3F;
         case ROULETTE -> 2.4F;
      };
   }

   public float hitHeight() {
      return 2.8F;
   }

   public double hitOffsetY() {
      return this.hitHeight() / 2.0;
   }

   public float hitCentreX() {
      return switch (this.kind) {
         case ROULETTE, BLACKJACK, POKER -> 0.5F;
         default -> 0.0F;
      };
   }

   public float hitCentreZ() {
      return switch (this.kind) {
         case DERBY -> -1.5F;
         default -> 0.0F;
         case ROULETTE, BLACKJACK -> 0.5F;
      };
   }

   public enum Kind {
      SLOT,
      WHEEL,
      DERBY,
      PLINKO,
      ROULETTE,
      BLACKJACK,
      POKER;

      public String key() {
         return this.name().toLowerCase(Locale.ROOT);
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

      public int columns() {
         if (this == SLOT) {
            return 1;
         } else if (this != BLACKJACK && this != POKER) {
            return this == ROULETTE ? 2 : 3;
         } else {
            return 4;
         }
      }

      public int rows() {
         switch (this) {
            case DERBY:
               return 4;
            case PLINKO:
            default:
               return 3;
            case ROULETTE:
               return 2;
            case BLACKJACK:
               return 2;
            case POKER:
               return 3;
         }
      }

      public int anchorColumn() {
         return this == SLOT ? 0 : 1;
      }

      public int anchorRow() {
         switch (this) {
            case WHEEL:
            case PLINKO:
               return 1;
            case DERBY:
               return 3;
            case ROULETTE:
            case BLACKJACK:
            default:
               return 0;
            case POKER:
               return 1;
         }
      }

      public int partCount() {
         return this.columns() * this.rows();
      }
   }
}
