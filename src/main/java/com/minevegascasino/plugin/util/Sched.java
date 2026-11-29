package com.minevegascasino.plugin.util;

import com.minevegascasino.plugin.i18n.Lang;
import com.minevegascasino.plugin.i18n.Msg;

import java.lang.reflect.Method;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

public final class Sched {
   private static final Logger LOGGER = Logger.getLogger(Sched.class.getName());
   public static final Sched.Handle NONE = () -> {};
   private static final boolean FOLIA = hasClass("io.papermc.paper.threadedregions.RegionizedServer");
   private static Object regionScheduler;
   private static Object globalScheduler;
   private static Object asyncScheduler;
   private static Method regionFixed;
   private static Method regionRun;
   private static Method regionDelayed;
   private static Method globalFixed;
   private static Method globalRun;
   private static Method globalDelayed;
   private static Method asyncFixed;
   private static Method asyncRunNow;
   private static Method asyncDelayed;
   private static Method entityRun;
   private static Method entityDelayed;
   private static Method scheduledCancel;

   private Sched() {
   }

   public static boolean folia() {
      return FOLIA && regionScheduler != null;
   }

   public static Sched.Handle timerAt(Plugin var0, Location var1, Runnable var2, long var3, long var5) {
      if (folia() && var1 == null) {
         return timerGlobal(var0, var2, var3, var5);
      } else {
         return folia() && regionFixed != null
            ? invoke(regionFixed, regionScheduler, var0, var1, wrap(var0, var2), var3, var5)
            : wrap(var0.getServer().getScheduler().runTaskTimer(var0, var2, var3, var5));
      }
   }

   public static Sched.Handle timerGlobal(Plugin var0, Runnable var1, long var2, long var4) {
      return folia() && globalFixed != null
         ? invoke(globalFixed, globalScheduler, var0, wrap(var0, var1), var2, var4)
         : wrap(var0.getServer().getScheduler().runTaskTimer(var0, var1, var2, var4));
   }

   public static Sched.Handle laterAt(Plugin var0, Location var1, Runnable var2, long var3) {
      return folia() && var1 != null && regionDelayed != null
         ? invoke(regionDelayed, regionScheduler, var0, var1, wrap(var0, var2), var3)
         : wrap(var0.getServer().getScheduler().runTaskLater(var0, var2, var3));
   }

   public static Sched.Handle later(Plugin var0, Runnable var1, long var2) {
      return folia() && globalDelayed != null
         ? invoke(globalDelayed, globalScheduler, var0, wrap(var0, var1), var2)
         : wrap(var0.getServer().getScheduler().runTaskLater(var0, var1, var2));
   }

   public static Sched.Handle run(Plugin var0, Runnable var1) {
      return folia() && globalRun != null
         ? invoke(globalRun, globalScheduler, var0, wrap(var0, var1))
         : wrap(var0.getServer().getScheduler().runTask(var0, var1));
   }

   public static Sched.Handle runAt(Plugin var0, Location var1, Runnable var2) {
      return folia() && var1 != null && regionRun != null
         ? invoke(regionRun, regionScheduler, var0, var1, wrap(var0, var2))
         : wrap(var0.getServer().getScheduler().runTask(var0, var2));
   }

   public static Sched.Handle async(Plugin var0, Runnable var1, long var2, long var4) {
      if (folia() && asyncRunNow != null) {
         if (var4 > 0L) {
            return invoke(asyncFixed, asyncScheduler, var0, wrap(var0, var1), var2 * 50L, var4 * 50L, TimeUnit.MILLISECONDS);
         } else {
            return var2 <= 0L
               ? invoke(asyncRunNow, asyncScheduler, var0, wrap(var0, var1))
               : invoke(asyncDelayed, asyncScheduler, var0, wrap(var0, var1), var2 * 50L, TimeUnit.MILLISECONDS);
         }
      } else {
         return var4 <= 0L
            ? wrap(var0.getServer().getScheduler().runTaskAsynchronously(var0, var1))
            : wrap(var0.getServer().getScheduler().runTaskTimerAsynchronously(var0, var1, var2, var4));
      }
   }

   public static void player(Plugin var0, Entity var1, Runnable var2) {
      if (var1 != null && var1.isValid()) {
         if (!folia()) {
            if (Bukkit.isPrimaryThread()) {
               var2.run();
            } else {
               var0.getServer().getScheduler().runTask(var0, var2);
            }
         } else {
            try {
               Object var3 = var1.getClass().getMethod("getScheduler").invoke(var1);
               if (var3 == null) {
                  return;
               }

               entityRun.invoke(var3, var0, wrap(var0, var2), null);
            } catch (Throwable var4) {
               var0.getLogger().warning(Lang.text("service.scheduler.player-failed", var4));
            }
         }
      }
   }

   public static void playerLater(Plugin var0, Entity var1, Runnable var2, long var3) {
      if (var1 != null && var1.isValid()) {
         if (!folia()) {
            var0.getServer().getScheduler().runTaskLater(var0, var2, var3);
         } else {
            try {
               Object var5 = var1.getClass().getMethod("getScheduler").invoke(var1);
               if (var5 == null) {
                  return;
               }

               entityDelayed.invoke(var5, var0, wrap(var0, var2), null, var3);
            } catch (Throwable var6) {
               var0.getLogger().warning(Lang.text("service.scheduler.player-delayed-failed", var6));
            }
         }
      }
   }

   public static void broadcast(Plugin var0, String var1) {
      if (!folia()) {
         var0.getServer().broadcast(Msg.component(var1), "bukkit.broadcast.user");
      } else {
         for (Player var3 : Bukkit.getOnlinePlayers()) {
            player(var0, var3, () -> var3.sendMessage(Msg.component(var1)));
         }
      }
   }

   public static void cancel(Sched.Handle var0) {
      if (var0 != null && var0 != NONE) {
         try {
            var0.cancel();
         } catch (Throwable var2) {
            LOGGER.log(Level.FINE, Lang.text("service.scheduler.failed", var2), var2);
         }
      }
   }

   private static boolean hasClass(String var0) {
      try {
         Class.forName(var0, false, Sched.class.getClassLoader());
         return true;
      } catch (Throwable var2) {
         return false;
      }
   }

   private static Consumer<Object> wrap(Plugin var0, Runnable var1) {
      return var2 -> {
         try {
            var1.run();
         } catch (Throwable var4) {
            var0.getLogger().log(Level.SEVERE, Lang.text("service.scheduler.timer-threw"), var4);
         }
      };
   }

   private static Sched.Handle invoke(Method var0, Object var1, Object... var2) {
      try {
         Object var3 = var0.invoke(var1, var2);
         return handleOf(var3);
      } catch (Throwable var4) {
         LOGGER.warning(Lang.text("service.scheduler.failed", var4));
         return NONE;
      }
   }

   private static Sched.Handle wrap(BukkitTask var0) {
      return var0 == null ? NONE : var0::cancel;
   }

   private static Sched.Handle handleOf(Object var0) {
      if (var0 == null) {
         return NONE;
      }

      Method var1 = scheduledCancel;
      if (var1 == null) {
         try {
            var1 = var0.getClass().getMethod("cancel");
         } catch (Throwable var3) {
            return NONE;
         }
      }

      Method var2 = var1;
      return () -> {
         try {
            var2.invoke(var0);
         } catch (Throwable var3x) {
            LOGGER.log(Level.FINE, Lang.text("service.scheduler.failed", var3x), var3x);
         }
      };
   }

   static {
      if (FOLIA) {
         try {
            Server var0 = Bukkit.getServer();
            Class<?> var1 = var0.getClass();
            regionScheduler = var1.getMethod("getRegionScheduler").invoke(var0);
            globalScheduler = var1.getMethod("getGlobalRegionScheduler").invoke(var0);
            asyncScheduler = var1.getMethod("getAsyncScheduler").invoke(var0);
            Class<?> var2 = regionScheduler.getClass();
            regionFixed = var2.getMethod("runAtFixedRate", Plugin.class, Location.class, Consumer.class, long.class, long.class);
            regionRun = var2.getMethod("run", Plugin.class, Location.class, Consumer.class);
            regionDelayed = var2.getMethod("runDelayed", Plugin.class, Location.class, Consumer.class, long.class);
            Class<?> var3 = globalScheduler.getClass();
            globalFixed = var3.getMethod("runAtFixedRate", Plugin.class, Consumer.class, long.class, long.class);
            globalRun = var3.getMethod("run", Plugin.class, Consumer.class);
            globalDelayed = var3.getMethod("runDelayed", Plugin.class, Consumer.class, long.class);
            Class<?> var4 = asyncScheduler.getClass();
            asyncFixed = var4.getMethod("runAtFixedRate", Plugin.class, Consumer.class, long.class, long.class, TimeUnit.class);
            asyncRunNow = var4.getMethod("runNow", Plugin.class, Consumer.class);
            asyncDelayed = var4.getMethod("runDelayed", Plugin.class, Consumer.class, long.class, TimeUnit.class);
            Class<?> entitySchedulerType = Class.forName("io.papermc.paper.threadedregions.scheduler.EntityScheduler");
            entityRun = entitySchedulerType.getMethod("run", Plugin.class, Consumer.class, Runnable.class);
            entityDelayed = entitySchedulerType.getMethod("runDelayed", Plugin.class, Consumer.class, Runnable.class, long.class);
         } catch (Throwable var6) {
            LOGGER.warning(Lang.text("service.scheduler.folia-fallback", var6));
         }
      }

      if (scheduledCancel == null) {
         try {
            scheduledCancel = Class.forName("io.papermc.paper.threadedregions.scheduler.ScheduledTask").getMethod("cancel");
         } catch (Throwable var5) {
            LOGGER.log(Level.FINE, Lang.text("service.scheduler.failed", var5), var5);
         }
      }
   }

   public interface Handle {
      void cancel();
   }
}
