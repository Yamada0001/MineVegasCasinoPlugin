package com.minevegascasino.plugin.data;

import com.minevegascasino.plugin.MineVegasCasinoPlugin;
import com.minevegascasino.plugin.config.SlotConfig;
import com.minevegascasino.plugin.games.blackjack.BlackjackGui;
import com.minevegascasino.plugin.games.blackjack.BlackjackTask;
import com.minevegascasino.plugin.games.derby.DerbyGui;
import com.minevegascasino.plugin.games.plinko.PlinkoGui;
import com.minevegascasino.plugin.games.poker.PokerLobby;
import com.minevegascasino.plugin.games.roulette.RouletteGui;
import com.minevegascasino.plugin.games.slot.SlotGui;
import com.minevegascasino.plugin.games.wheel.WheelGui;
import com.minevegascasino.plugin.i18n.Lang;
import com.minevegascasino.plugin.i18n.Msg;
import com.minevegascasino.plugin.machine.Machine;
import com.minevegascasino.plugin.machine.MachineRef;
import com.minevegascasino.plugin.machine.MachineView;
import com.minevegascasino.plugin.machine.MachineManager;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

public final class RankGui {
   public static final int ENTRY_SLOT = 7;
   public static final int BACK_SLOT = 49;
   public static final int CLOSE_SLOT = 53;

   static int rowSlot(int index) {
      return 11 + index / 5 * 9 + index % 5;
   }

   private RankGui() {
   }

   public static void addEntry(MineVegasCasinoPlugin var0, Inventory var1, Machine var2) {
      if (var0.cfg().rankEnabled) {
         var1.setItem(ENTRY_SLOT, entry(var0, var2));
      }
   }

   public static ItemStack entry(MineVegasCasinoPlugin var0, Machine var1) {
      return WheelGui.item(Material.GOLD_BLOCK, Lang.text("game.rank.entry-name"), entryLore(var0, var1));
   }

   public static List<String> entryLore(MineVegasCasinoPlugin var0, Machine var1) {
      SlotConfig var2 = var0.cfg();
      Ranking var3 = var0.rank();
      List<Ranking.Row> var4 = rows(var0, var1);
      ArrayList<String> var5 = new ArrayList<>(var2.rankSize + 4);
      if (var4.isEmpty()) {
         var5.add(var2.rankNoData);
         var5.add(Lang.text("game.rank.empty-first"));
      } else {
         var5.add(Lang.text("game.rank.entry-top", var2.rankSize));
         var5.addAll(lines(var4, var2.rankSize));
         var5.add("");
         var5.add(Lang.text("game.rank.entry-count", var3 == null ? var4.size() : var3.size(var1)));
      }

      var5.add("");
      var5.add(Lang.text("game.rank.entry-open"));
      return var5;
   }

   public static void open(MineVegasCasinoPlugin var0, Player var1, Machine var2) {
      if (!var0.machines().isCurrent(var2)) { var1.closeInventory(); return; }
      SlotConfig var3 = var0.cfg();
      if (!var3.rankEnabled) return;
      RankGui.Holder var4 = new RankGui.Holder(var2);
      Inventory var5 = Bukkit.createInventory(var4, 54, Msg.component(Lang.text("game.rank.title", var2.name)));
      var4.bind(var5);
      WheelGui.fillDark(var5);
      Machine.Totals totals = var2.totals();
      long var6 = Math.round(totals.moneyIn());
      List<Ranking.Row> var8 = rows(var0, var2);
      var5.setItem(
         4,
         WheelGui.item(
            Material.SUNFLOWER,
            Lang.text("game.rank.name", var2.name),
            List.of(
               Lang.text("game.rank.total-wagered", MachineManager.fmt(var6)),
               Lang.text("game.rank.total-paid", MachineManager.fmt(Math.round(totals.moneyOut()))),
               Lang.text("game.rank.rounds", totals.spins()),
               Lang.text("game.rank.rule")
            )
         )
      );

      for (int var9 = 0; var9 < var8.size() && var9 < var3.rankSize; var9++) {
         Ranking.Row var10 = var8.get(var9);
         double var11 = var6 > 0L ? var10.in * 100.0 / var6 : 0.0;
         int var13 = rowSlot(var9);
         var5.setItem(
            var13,
            WheelGui.item(
               icon(var9),
               Lang.text("game.rank.row-name", var9 < 3 ? "&6&l" : "&f&l", var10.rank, var10.name),
               List.of(
                  Lang.text("game.rank.total-wagered", MachineManager.fmt(var10.in)),
                  Lang.text("game.rank.row-share", String.format("%.1f%%", var11)),
                  Lang.text("game.rank.row-machine", MachineManager.kindName(var2.kind), var2.name)
               )
            )
         );
      }

      var5.setItem(BACK_SLOT, WheelGui.item(Material.ARROW, Lang.text("game.common.back"), List.of(Lang.text("game.rank.back-panel"))));
      var5.setItem(CLOSE_SLOT, WheelGui.item(Material.BARRIER, Lang.text("game.common.close"), List.of()));
      var1.openInventory(var5);
   }

   public static void backTo(MineVegasCasinoPlugin var0, Player var1, Machine var2) {
      if (!var0.machines().isCurrent(var2)) { var1.closeInventory(); return; }
      switch (var2.kind) {
         case WHEEL:
            WheelGui.openPanel(var0, var1, var2);
            break;
         case DERBY:
            DerbyGui.open(var0, var1, var2);
            break;
         case PLINKO:
            PlinkoGui.open(var0, var1, var2);
            break;
         case ROULETTE:
            RouletteGui.open(var0, var1, var2);
            break;
         case POKER:
            PokerLobby.open(var0, var1, var2);
            break;
         case BLACKJACK:
            BlackjackTask var3 = var0.blackjackTask(var2);
            if (var3 != null && var3.playerId().equals(var1.getUniqueId())) {
               BlackjackGui.openTurn(var0, var1, var3);
            } else {
               BlackjackGui.open(var0, var1, var2);
            }
            break;
         case SICBO, MINES, SCRATCH, PRESSDICE, MEMORY, VOYAGE:
            var0.startSpin(var1, var2);
            break;
         default:
            SlotGui.openPanel(var0, var1, var2);
      }
   }

   private static List<Ranking.Row> rows(MineVegasCasinoPlugin var0, Machine var1) {
      Ranking var2 = var0.rank();
      return var2 == null ? List.of() : var2.top(var1, var0.cfg().rankSize);
   }

   static List<String> lines(List<Ranking.Row> var0, int var1) {
      ArrayList<String> var2 = new ArrayList<>(Math.min(var1, var0.size()));

      for (int var3 = 0; var3 < var0.size() && var3 < var1; var3++) {
         Ranking.Row var4 = var0.get(var3);
         var2.add(Lang.text("game.rank.preview-row", shade(var3), var4.rank, var4.name, MachineManager.fmt(var4.in)));
      }

      return var2;
   }

   private static String shade(int var0) {
      return switch (var0) {
         case 0 -> "&6";
         case 1 -> "&7";
         case 2 -> "&e";
         default -> "&8";
      };
   }

   private static Material icon(int var0) {
      return switch (var0) {
         case 0 -> Material.NETHER_STAR;
         case 1 -> Material.GOLD_BLOCK;
         case 2 -> Material.GOLD_INGOT;
         default -> Material.IRON_INGOT;
      };
   }

   public static final class Holder implements InventoryHolder, MachineView {
      private final MachineRef ref;

      @Override
      public MachineRef machineRef() { return this.ref; }
      public final Machine machine;
      private Inventory inv;

      Holder(Machine var1) {
         this.machine = var1;
         this.ref = MachineRef.capture(var1);
      }

      void bind(Inventory var1) {
         this.inv = var1;
      }

      @Override
      public @org.jetbrains.annotations.NotNull Inventory getInventory() {
         return java.util.Objects.requireNonNull(this.inv, "Inventory must be bound before use");
      }
   }
}
