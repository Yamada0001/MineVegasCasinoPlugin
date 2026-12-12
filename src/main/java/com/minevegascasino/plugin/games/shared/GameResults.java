package com.minevegascasino.plugin.games.shared;

import com.minevegascasino.plugin.MineVegasCasinoPlugin;
import com.minevegascasino.plugin.games.wheel.WheelGui;
import com.minevegascasino.plugin.i18n.Lang;
import com.minevegascasino.plugin.i18n.Msg;
import com.minevegascasino.plugin.machine.Machine;
import com.minevegascasino.plugin.machine.MachineRef;
import com.minevegascasino.plugin.util.Sched;
import java.time.Duration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.LongPredicate;
import java.util.logging.Level;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Player;

/** A transient inbox for notifications, never for replaying settlement. */
public final class GameResults {
   private final Map<UUID, LinkedHashMap<Long, Consumer<Player>>> pending = new HashMap<>();
   private long sequence;

   public void publish(MineVegasCasinoPlugin plugin, UUID id, Consumer<Player> result) {
      long ticket = enqueue(id, result);
      try {
         Player player = Bukkit.getPlayer(id);
         if (player != null) Sched.player(plugin, player, () -> deliver(plugin, player));
      } catch (RuntimeException ex) {
         plugin.getLogger().log(Level.WARNING, "Could not schedule game result delivery", ex);
      }
      // Paper often delivers inline. A delayed expiry must never capture the result or its task.
      if (!pending(id, ticket)) return;
      try {
         if (Sched.later(plugin, () -> expire(id, ticket), 12_000L) == Sched.NONE) expire(id, ticket);
      } catch (RuntimeException ex) {
         expire(id, ticket);
         plugin.getLogger().log(Level.WARNING, "Could not schedule game result expiry", ex);
      }
   }

   synchronized long enqueue(UUID id, Consumer<Player> result) {
      long ticket = ++sequence;
      pending.computeIfAbsent(id, ignored -> new LinkedHashMap<>()).put(ticket, result);
      return ticket;
   }

   synchronized boolean pending(UUID id, long ticket) {
      var queue = pending.get(id);
      return queue != null && queue.containsKey(ticket);
   }

   synchronized void expire(UUID id, long ticket) {
      var queue = pending.get(id);
      if (queue != null) {
         queue.remove(ticket);
         if (queue.isEmpty()) pending.remove(id);
      }
   }

   synchronized Consumer<Player> poll(UUID id) {
      var queue = pending.get(id);
      if (queue == null) return null;
      var result = queue.pollFirstEntry().getValue();
      if (queue.isEmpty()) pending.remove(id);
      return result;
   }

   public void deliver(MineVegasCasinoPlugin plugin, Player player) {
      UUID id = player.getUniqueId();
      while (player.isOnline() && Bukkit.getPlayer(id) == player) {
         var result = poll(id);
         if (result == null) return;
         try { result.accept(player); }
         catch (RuntimeException ex) {
            plugin.getLogger().log(Level.WARNING, "Game result notification failed", ex);
         }
      }
   }

   public static void showTitle(MineVegasCasinoPlugin plugin, Player player, String title, String subtitle) {
      try {
         var serializer = LegacyComponentSerializer.legacySection();
         player.showTitle(Title.title(serializer.deserialize(Msg.c(title)), serializer.deserialize(Msg.c(subtitle)),
             Title.Times.times(Duration.ofMillis(150), Duration.ofSeconds(3), Duration.ofMillis(400))));
      } catch (RuntimeException | LinkageError | AssertionError ex) {
         plugin.getLogger().log(Level.FINE, Lang.text("diagnostics.player-notification-failed"), ex);
      }
   }

   public static void showSettlement(MineVegasCasinoPlugin plugin, Player player, long stake, long due, boolean failed) {
      long net = due - stake;
      String outcome = failed ? "pending" : net > 0 ? "win" : net < 0 ? "loss" : "even";
      String title = Lang.text("game.common.net-" + outcome, Math.abs(net));
      String subtitle = Lang.text(failed ? "game.common.net-review" : "game.common.net-detail", stake, due);
      showTitle(plugin, player, title, subtitle);
   }

   public synchronized void clear() { pending.clear(); }

   record Payment(long paid, boolean failed) {
      boolean shouldBroadcast(double multiplier, double minimum, long minimumPay) {
         return paid > 0 && minimum > 0 && multiplier >= minimum && paid >= minimumPay;
      }
   }

   static Payment account(Machine machine, int bet, long due, LongPredicate deposit) {
      boolean failed = due > 0 && !deposit.test(due);
      long paid = failed ? 0 : due;
      machine.recordRound(bet, paid);
      return new Payment(paid, failed);
   }

   /** One-way animations own the stake from begin until either settlement or abort, never both. */
   public abstract static class Animation implements Runnable, GameTask {
      protected final String playerName;
      protected final int bet;
      protected int frame;
      private final UUID playerId;
      private boolean begun;
      private boolean settled;
      private Sched.Handle handle = Sched.NONE;

      protected Animation(Player player, int bet) {
         this.playerId = player.getUniqueId();
         this.playerName = player.getName();
         this.bet = bet;
      }

      @Override public final UUID playerId() { return playerId; }
      protected abstract MineVegasCasinoPlugin plugin();
      protected abstract MachineRef machineRef();
      protected abstract boolean done();
      protected abstract void markDone();
      protected abstract void start();
      protected abstract void tick();
      protected abstract void reset(boolean aborted);
      protected abstract long pay();
      protected abstract void result(boolean broadcast);

      public final boolean active() {
         return !done() && machineRef().isCurrent(plugin().machines()) && plugin().taskActive(this);
      }

      public final synchronized void begin() {
         if (begun || done()) return;
         begun = true;
         if (!machineRef().isCurrent(plugin().machines())) { abort(); return; }
         machine().busy = true;
         plugin().track(this);
         start();
         handle = Sched.timerAt(plugin(), machine().at(), this, 1L, 1L);
         if (handle == Sched.NONE) abort();
      }

      @Override public final synchronized void run() {
         if (done()) return;
         try {
            if (!active()) { abort(); return; }
            frame++;
            tick();
         } catch (Throwable failure) {
            plugin().getLogger().log(Level.SEVERE, Lang.text("game.common.animation-failed", machine().name), failure);
            abort();
         }
      }

      protected final void advance(int resultTick, int endTick) {
         if (done()) return;
         if (!settled && frame >= resultTick) {
            settled = true; // Even reentrant aborts during a deposit must not return the stake.
            settle();
         }
         if (frame >= endTick) stop(false);
      }

      protected double multiplier() { return (double) pay() / bet; }

      protected String ledgerNote(boolean failed) {
         return failed ? Lang.text("game.slot.ledger-payout-failed", machine().kind.displayName(), WheelGui.fmt(multiplier())) : null;
      }

      private void settle() {
         var plugin = plugin();
         var machine = machine();
         var cfg = plugin.cfg();
         Payment payment = account(machine, bet, pay(), amount -> plugin.eco().give(Bukkit.getOfflinePlayer(playerId), amount));
         plugin.rank().add(machine, playerId, playerName, bet);
         plugin.requestSave();
         plugin.book(machine, playerId, playerName, bet, payment.paid(), ledgerNote(payment.failed()));
         if (payment.failed()) {
            plugin.getLogger().warning(Lang.text("game.slot.payout-failed-log", playerName, pay(), machine.name, bet, multiplier()));
            String message = Lang.text("game.arcade.payment-failed", pay());
            long due = pay();
            plugin.gameResults().publish(plugin, playerId, player -> {
               showSettlement(plugin, player, bet, due, true);
               plugin.msg().send(player, message);
            });
            return;
         }
         result(payment.shouldBroadcast(multiplier(), cfg.broadcastMin, cfg.broadcastMinPay));
      }

      protected final void win(String line, String title) {
         announce(winMessage(line), title, Lang.text("game.common.result-payout", pay()));
      }

      protected final String winMessage(String line) {
         return Msg.fill(plugin().cfg().msgWin, "line", Msg.c(line), "pay", String.valueOf(pay()));
      }

      protected final void announce(String message, String title, String subtitle) {
         announce(message, title, subtitle, null);
      }

      protected final void announce(String message, String title, String subtitle, Consumer<Player> sound) {
         var plugin = plugin();
         long paid = pay();
         plugin.gameResults().publish(plugin, playerId, player -> {
            showSettlement(plugin, player, bet, paid, false);
            plugin.msg().send(player, message);
            if (paid == 0) plugin.msg().raw(player, title + " &r" + subtitle);
            if (sound != null) sound.accept(player);
         });
      }

      protected final void broadcast(String text) { Sched.broadcast(plugin(), Msg.c(text)); }

      protected final void play(Sound sound, float volume, float pitch) {
         World world = Bukkit.getWorld(machine().worldName);
         if (world != null) world.playSound(machine().center(world), sound, volume, pitch);
      }

      @Override public final synchronized void abort() { stop(true); }

      private void stop(boolean aborted) {
         if (done()) return;
         markDone();
         var plugin = plugin();
         var machine = machine();
         Sched.cancel(handle);
         if (machineRef().token().equals(machine.token()) || machine.retired()) machine.busy = false;
         plugin.untrack(this);
         try {
            if (machineRef().isCurrent(plugin.machines())) {
               reset(aborted);
               plugin.machines().setLabel(machine, plugin.cfg().labelFor(machine.kind));
            }
         } catch (RuntimeException ex) {
            plugin.getLogger().log(Level.WARNING, Lang.text("game.common.animation-failed", machine.name), ex);
         }
         if (!aborted) return;
         if (settled) {
            plugin.getLogger().info(Lang.text("game.common.refund-skipped", playerName, machine.name));
            return;
         }
         boolean refunded = plugin.eco().give(Bukkit.getOfflinePlayer(playerId), bet);
         String key = "game." + machine.kind.key() + (refunded ? ".refund-log-ok" : ".refund-log-failed");
         plugin.getLogger().warning(Lang.text(key, playerName, machine.name, bet));
         Player player = Bukkit.getPlayer(playerId);
         Sched.player(plugin, player, () -> plugin.msg().send(player,
             refunded ? Lang.text("game.common.refund-ok", bet) : Lang.text("game.common.refund-failed")));
      }
   }
}
