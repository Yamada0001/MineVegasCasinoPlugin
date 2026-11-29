package com.minevegascasino.plugin.util;

import com.minevegascasino.plugin.MineVegasCasinoPlugin;
import com.minevegascasino.plugin.i18n.Lang;

import io.papermc.paper.event.player.AsyncChatEvent;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.logging.Level;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

public final class ChatInput implements Listener {
   private static final long TIMEOUT_MS = 120000L;
   private final MineVegasCasinoPlugin plugin;
   private final Map<UUID, Pending> pending = new ConcurrentHashMap<>();

   public ChatInput(MineVegasCasinoPlugin plugin) {
      this.plugin = plugin;
   }

   public void ask(Player player, String prompt, Consumer<String> action) {
      if (player != null && action != null) {
         this.pending.put(player.getUniqueId(), new Pending(action, System.currentTimeMillis() + TIMEOUT_MS));
         this.plugin.msg().send(player, prompt);
         this.plugin.msg().send(player, Lang.text("hardening.chat.prompt"));
      }
   }

   public boolean cancel(Player player) {
      return player != null && this.pending.remove(player.getUniqueId()) != null;
   }

   public boolean waiting(Player player) {
      return player != null && this.pending.containsKey(player.getUniqueId());
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void onAsyncChat(AsyncChatEvent event) {
      Player player = event.getPlayer();
      UUID id = player.getUniqueId();
      Pending prompt = this.pending.get(id);
      if (prompt == null) {
         return;
      }
      event.setCancelled(true);
      Pending claimed = new Pending(null, prompt.expire);
      if (prompt.action == null || !this.pending.replace(id, prompt, claimed)) {
         return;
      }
      String input = PlainTextComponentSerializer.plainText().serialize(event.message()).trim();
      long received = System.currentTimeMillis();
      try {
         if (player.getScheduler().run(this.plugin, task -> this.complete(player, id, prompt, claimed, input, received),
            () -> this.pending.remove(id, claimed)) == null) {
            this.pending.remove(id, claimed);
         }
      } catch (RuntimeException ex) {
         this.pending.remove(id, claimed);
         this.plugin.getLogger().log(Level.WARNING, Lang.text("hardening.chat.schedule_error"), ex);
      }
   }

   private void complete(Player player, UUID id, Pending prompt, Pending claimed, String input, long received) {
      if (!this.pending.remove(id, claimed) || !player.isOnline()) {
         return;
      }
      if (received >= prompt.expire || System.currentTimeMillis() >= prompt.expire) {
         this.plugin.msg().send(player, Lang.text("hardening.chat.expired"));
      } else if (input.isEmpty()) {
         this.plugin.msg().send(player, Lang.text("hardening.chat.empty"));
      } else if (input.equalsIgnoreCase("取消") || input.equalsIgnoreCase("cancel") || input.equalsIgnoreCase("q")) {
         this.plugin.msg().send(player, Lang.text("hardening.chat.cancelled"));
      } else {
         try {
            prompt.action.accept(input);
         } catch (RuntimeException ex) {
            this.plugin.getLogger().log(Level.WARNING, Lang.text("hardening.chat.action_error"), ex);
            this.plugin.msg().send(player, Lang.text("hardening.chat.failed"));
         }
      }
   }

   @EventHandler
   public void onQuit(PlayerQuitEvent event) {
      this.cancel(event.getPlayer());
   }

   private record Pending(Consumer<String> action, long expire) {
      // Each request is a distinct compare-and-remove token, even with equal content.
      @Override
      public boolean equals(Object other) {
         return this == other;
      }

      @Override
      public int hashCode() {
         return System.identityHashCode(this);
      }
   }
}
