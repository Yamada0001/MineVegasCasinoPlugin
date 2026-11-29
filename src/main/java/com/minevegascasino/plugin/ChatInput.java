package com.minevegascasino.plugin;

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
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerQuitEvent;

public final class ChatInput implements Listener {
   private static final long TIMEOUT_MS = 120000L;
   private final MineVegasCasinoPlugin plugin;
   private final Map<UUID, ChatInput.Pending> pending = new ConcurrentHashMap<>();

   public ChatInput(MineVegasCasinoPlugin var1) {
      this.plugin = var1;
   }

   public void ask(Player var1, String var2, Consumer<String> var3) {
      if (var1 != null && var3 != null) {
         this.pending.put(var1.getUniqueId(), new ChatInput.Pending(var3, System.currentTimeMillis() + 120000L));
         this.plugin.msg().send(var1, var2);
         this.plugin.msg().send(var1, "&8直接打在聊天框里，输入 &f取消 &8放弃（两分钟内有效）");
      }
   }

   public boolean cancel(Player var1) {
      return var1 != null && this.pending.remove(var1.getUniqueId()) != null;
   }

   public boolean waiting(Player var1) {
      return var1 != null && this.pending.containsKey(var1.getUniqueId());
   }

   @EventHandler(priority = EventPriority.LOWEST)
   public void onChat(AsyncPlayerChatEvent var1) {
      this.handle(var1.getPlayer(), var1.getMessage(), () -> var1.setCancelled(true));
   }

   @EventHandler(priority = EventPriority.LOWEST)
   public void onAsyncChat(AsyncChatEvent var1) {
      String var2 = PlainTextComponentSerializer.plainText().serialize(var1.message());
      this.handle(var1.getPlayer(), var2, () -> var1.setCancelled(true));
   }

   private void handle(Player var1, String var2, Runnable var3) {
      ChatInput.Pending var4 = this.pending.remove(var1.getUniqueId());
      if (var4 != null) {
         var3.run();
         String var5 = var2 == null ? "" : var2.trim();
         if (System.currentTimeMillis() > var4.expire) {
            this.plugin.msg().send(var1, "&c等太久了，这次输入作废，重新点一下按钮。");
         } else if (var5.isEmpty()) {
            this.plugin.msg().send(var1, "&c内容不能是空的，重新点一下按钮。");
         } else if (!var5.equalsIgnoreCase("取消") && !var5.equalsIgnoreCase("cancel") && !var5.equalsIgnoreCase("q")) {
            Sched.player(this.plugin, var1, () -> {
               try {
                  var4.action.accept(var5);
               } catch (RuntimeException var5x) {
                  this.plugin.getLogger().log(Level.WARNING, "[商店编辑] 处理输入失败：" + var5, var5x);
                  this.plugin.msg().send(var1, "&c这次改动没成功，看控制台日志。");
               }
            });
         } else {
            this.plugin.msg().send(var1, "&7已取消。");
         }
      }
   }

   @EventHandler
   public void onQuit(PlayerQuitEvent var1) {
      this.pending.remove(var1.getPlayer().getUniqueId());
   }

   private static final class Pending {
      final Consumer<String> action;
      final long expire;

      Pending(Consumer<String> var1, long var2) {
         this.action = var1;
         this.expire = var2;
      }
   }
}
