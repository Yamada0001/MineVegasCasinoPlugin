import com.minevegascasino.plugin.machine.Machine;
import com.minevegascasino.plugin.machine.MachineManager;
import com.minevegascasino.plugin.machine.MachineRef;
import com.minevegascasino.plugin.machine.MachineView;
import com.minevegascasino.plugin.games.shared.GameTask;
import java.lang.reflect.Field;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Serverless checks of actual runtime identity and stale-task guards; not a Paper/Folia server test. */
public final class MachineLifecycleChecks {
   private static int checks;

   public static void main(String[] args) throws Exception {
      // Bypass only the JavaPlugin-bound constructor. No Bukkit server or scheduler is simulated.
      sun.misc.Unsafe allocator = allocator();
      MachineManager manager = (MachineManager) allocator.allocateInstance(MachineManager.class);
      Map<String, Machine> registry = new ConcurrentHashMap<>();
      field(MachineManager.class, "machines").set(manager, registry);
      Machine old = machine("same");
      Machine replacement = machine("same");
      MachineRef ref = MachineRef.capture(old);
      registry.put("same", old);
      check(manager.isCurrent(old) && ref.isCurrent(manager), "registered object rejected");
      check(!manager.isCurrent(replacement), "same name mistaken for object identity");
      String tag = old.instanceTag();
      old.renewToken();
      check(manager.isCurrent(old) && !ref.isCurrent(manager), "epoch renewal did not invalidate captured ref");
      check(tag.equals(old.instanceTag()), "epoch renewal changed the physical instance identity");
      MachineRef renewed = MachineRef.capture(old);
      registry.put("same", replacement);
      check(!manager.isCurrent(old) && !renewed.isCurrent(manager), "replaced machine still current");
      check(!registry.remove("same", old) && registry.get("same") == replacement, "conditional delete removed successor");
      check(old.retire() && !old.retire(), "retirement is not idempotent");
      UUID token = old.token();
      old.renewToken();
      check(old.retired() && old.token().equals(token), "renewal resurrected retired instance");
      registry.put("same", old);
      check(!manager.isCurrent(old) && !MachineRef.capture(old).isCurrent(manager), "retired object republished as current");
      check(!old.instanceTag().equals(replacement.instanceTag()), "same-name instances share entity generation");
      check(!manager.isCurrent(null) && manager.get(null) == null, "null machine accepted");

      for (String gui : new String[]{"slot.SlotGui", "wheel.WheelGui", "derby.DerbyGui", "plinko.PlinkoGui", "roulette.RouletteGui", "blackjack.BlackjackGui", "poker.PokerGui", "poker.PokerLobby", "poker.PokerRound"}) {
         Class<?> holder = Class.forName("com.minevegascasino.plugin.games." + gui + "$Holder");
         check(MachineView.class.isAssignableFrom(holder), "holder lacks shared stale-view contract: " + gui);
      }
      check(MachineView.class.isAssignableFrom(Class.forName("com.minevegascasino.plugin.data.RankGui$Holder")), "rank holder lacks captured epoch");
      check(MachineView.class.isAssignableFrom(Class.forName("com.minevegascasino.plugin.games.arcade.ArcadeGui$Holder")), "new game holder lacks shared stale-view contract");
      for (Machine.Kind kind : Machine.Kind.values()) {
         String key = "deleted-" + kind.key();
         Machine deleted = new Machine(kind, key, "world", 0, 64, 0, 0);
         registry.put(key, deleted);
         MachineRef captured = MachineRef.capture(deleted);
         deleted.retire();
         registry.remove(key, deleted);
         check(!captured.isCurrent(manager), "deleted game kept a current GUI token: " + kind);
         check(!manager.ensure(deleted), "deleted game reached entity repair: " + kind);
         Machine rebuilt = new Machine(kind, key, "world", 0, 64, 0, 0);
         registry.put(key, rebuilt);
         check(manager.isCurrent(rebuilt) && !captured.isCurrent(manager) && !manager.ensure(deleted),
            "old game ensured or adopted a same-name successor: " + kind);
      }
      var holderClass = Class.forName("com.minevegascasino.plugin.games.derby.DerbyGui$Holder");
      var holderConstructor = holderClass.getDeclaredConstructor(Machine.class);
      holderConstructor.setAccessible(true);
      Machine held = machine("held");
      registry.put("held", held);
      MachineView holder = (MachineView) holderConstructor.newInstance(held);
      check(holder.machine() == held && holder.machineRef().isCurrent(manager), "holder did not capture its actual machine");
      held.renewToken();
      check(!holder.machineRef().isCurrent(manager), "old holder silently picked up a new epoch");

      var plugin = (com.minevegascasino.plugin.MineVegasCasinoPlugin) allocator.allocateInstance(com.minevegascasino.plugin.MineVegasCasinoPlugin.class);
      field(plugin.getClass(), "machines").set(plugin, manager);
      Set<GameTask> running = ConcurrentHashMap.newKeySet();
      field(plugin.getClass(), "running").set(plugin, running);
      Map<UUID, Machine> playerClaims = new ConcurrentHashMap<>();
      field(plugin.getClass(), "playerClaims").set(plugin, playerClaims);
      field(plugin.getClass(), "acceptingGames").setBoolean(plugin, true);
      reservations(plugin, registry, running, playerClaims);
      lifecycleLock(plugin, registry);
      for (String game : new String[]{"slot.SpinTask", "wheel.WheelTask", "derby.DerbyTask", "plinko.PlinkoTask", "roulette.RouletteTask", "blackjack.BlackjackTask", "poker.PokerTask", "poker.PokerRound"}) {
         Class<?> type = Class.forName("com.minevegascasino.plugin.games." + game);
         Object task = allocator.allocateInstance(type);
         field(type, "done").setBoolean(task, true);
         check(!(Boolean) type.getMethod("active").invoke(task), "done task still active: " + game);
         type.getMethod("run").invoke(task); // Must not touch absent plugin/world state.
         type.getMethod("abort").invoke(task); // Repeated abort must be a no-op before any refund access.
         type.getMethod("abort").invoke(task);
         check(GameTask.class.isAssignableFrom(type), "task lost shared lifecycle interface: " + game);
         if (game.equals("blackjack.BlackjackTask")) {
            check(!(Boolean) type.getMethod("canDouble").invoke(task), "done blackjack accepts double");
            for (String action : new String[]{"hit", "stand", "doubleDown"}) type.getMethod(action).invoke(task);
         } else if (game.equals("poker.PokerTask")) {
            check(!(Boolean) type.getMethod("canCall").invoke(task) && !(Boolean) type.getMethod("canFold").invoke(task), "done solo poker accepts paid actions");
            type.getMethod("call").invoke(task);
            type.getMethod("fold").invoke(task);
         } else if (game.equals("poker.PokerRound")) {
            UUID player = UUID.randomUUID();
            check(!(Boolean) type.getMethod("canAct", UUID.class).invoke(task, player), "done round accepts action");
            for (String action : new String[]{"call", "raise", "fold"}) type.getMethod(action, UUID.class).invoke(task, player);
         }
         Machine owner = machine("task");
         registry.put("task", owner);
         field(type, "machine").set(task, owner);
         field(type, "machineRef").set(task, MachineRef.capture(owner));
         field(type, "plugin").set(task, plugin);
         field(type, "done").setBoolean(task, false);
         check(!(Boolean) type.getMethod("active").invoke(task), "untracked task still active: " + game);
         running.add((GameTask) task);
         check((Boolean) type.getMethod("active").invoke(task), "valid tracked task rejected: " + game);
         running.remove((GameTask) task);
         check(!(Boolean) type.getMethod("active").invoke(task), "untrack did not reject stale actions: " + game);
         running.add((GameTask) task);
         owner.renewToken();
         check(!(Boolean) type.getMethod("active").invoke(task), "old task adopted renewed epoch: " + game);
         registry.put("task", machine("task"));
         check(!(Boolean) type.getMethod("active").invoke(task), "old task adopted same-name replacement: " + game);
         if (game.equals("blackjack.BlackjackTask")) {
            field(type, "phase").setInt(task, 1);
            field(type, "pn").setInt(task, 2);
            check(!(Boolean) type.getMethod("canDouble").invoke(task), "stale blackjack can pay for double");
            type.getMethod("doubleDown").invoke(task);
         } else if (game.equals("poker.PokerTask")) {
            field(type, "phase").setInt(task, 1);
            check(!(Boolean) type.getMethod("canCall").invoke(task) && !(Boolean) type.getMethod("canFold").invoke(task), "stale poker can pay for call");
            type.getMethod("call").invoke(task);
         }
         running.remove((GameTask) task);
      }
      UUID participant = UUID.randomUUID();
      GameTask single = new GameTask() {
         public Machine machine() { return replacement; }
         public UUID playerId() { return participant; }
         public void abort() {}
      };
      check(single.participantIds().equals(Set.of(participant)), "default participant claim differs");
      for (Machine.Kind kind : Machine.Kind.values()) if (kind.arcade()) {
         Machine arcade = new Machine(kind, kind.key(), "world", 0, 64, 0, 0);
         int expected = switch (kind) {
            case SICBO -> 10; case MINES -> 31; case SCRATCH -> 15;
            case PRESSDICE -> 13; case MEMORY -> 30; case VOYAGE -> 28;
            default -> throw new AssertionError("Unexpected arcade kind");
         };
         check(kind.partCount() == 4 && MachineManager.expectedEntities(arcade) == expected, "arcade entity count differs: " + kind);
         check(Machine.Kind.of(kind.key()) == kind, "arcade lowercase persistence failed: " + kind);
      }
      System.out.println("MachineLifecycleChecks: " + checks + " serverless checks passed");
   }

   private static void reservations(com.minevegascasino.plugin.MineVegasCasinoPlugin plugin, Map<String, Machine> registry,
                                    Set<GameTask> running, Map<UUID, Machine> claims) throws Exception {
      Machine first = machine("claim-first");
      Machine second = machine("claim-second");
      Machine third = machine("claim-third");
      registry.put(first.name, first);
      registry.put(second.name, second);
      registry.put(third.name, third);
      UUID alice = UUID.randomUUID();
      UUID bob = UUID.randomUUID();
      UUID carol = UUID.randomUUID();
      Set<UUID> aliceOnly = Set.of(alice);
      Set<UUID> bobOnly = Set.of(bob);
      Set<UUID> group = Set.of(alice, bob, carol);

      check(plugin.reservePlayers(first, aliceOnly), "first player reservation rejected");
      check(first.busy && claims.get(alice) == first, "reservation did not claim player and machine atomically");
      check(!plugin.reservePlayers(second, aliceOnly), "two machines reserved the same player");
      check(!second.busy && claims.size() == 1, "failed cross-machine reservation changed claims or busy");
      check(!plugin.reservePlayers(first, bobOnly), "same machine admitted a second pending launch");
      check(!claims.containsKey(bob), "failed same-machine launch leaked player reservation");
      plugin.releasePlayers(second, aliceOnly);
      check(claims.get(alice) == first && first.busy, "unrelated machine released another launch's claim");
      plugin.releasePlayers(first, aliceOnly);
      check(claims.isEmpty() && !first.busy, "pending launch release did not clear claim and busy");
      check(plugin.reservePlayers(second, aliceOnly), "released player could not retry on another machine");
      plugin.releasePlayers(second, aliceOnly);
      check(plugin.reservePlayers(first, bobOnly), "released machine could not accept a different player");
      plugin.releasePlayers(first, bobOnly);

      check(plugin.reservePlayers(second, bobOnly), "conflict fixture could not reserve player");
      check(!plugin.reservePlayers(first, group), "multiplayer reservation ignored an existing player claim");
      check(claims.size() == 1 && claims.get(bob) == second && !first.busy,
         "failed multiplayer reservation partially reserved free players");
      plugin.releasePlayers(second, bobOnly);
      check(plugin.reservePlayers(first, group), "multiplayer reservation rejected all-free group");
      check(first.busy && claims.keySet().equals(group) && claims.values().stream().allMatch(machine -> machine == first),
         "multiplayer reservation did not claim every participant");
      check(!plugin.reservePlayers(second, Set.of(carol)), "another machine stole a multiplayer participant");
      plugin.releasePlayers(first, aliceOnly);
      check(first.busy && !claims.containsKey(alice) && claims.get(bob) == first && claims.get(carol) == first,
         "partial release cleared remaining multiplayer claims or machine busy");
      plugin.releasePlayers(first, Set.of(bob, carol));
      check(claims.isEmpty() && !first.busy, "last multiplayer release did not clear machine busy");

      check(plugin.reservePlayers(first, group), "tracked multiplayer fixture reservation rejected");
      GameTask groupTask = task(first, group);
      plugin.track(groupTask);
      plugin.releasePlayers(first, group);
      check(running.contains(groupTask) && claims.keySet().equals(group) && first.busy,
         "release stole participants still owned by a running task");
      UUID separate = UUID.randomUUID();
      check(plugin.reservePlayers(second, Set.of(separate)), "independent tracked fixture reservation rejected");
      GameTask otherTask = task(second, Set.of(separate));
      plugin.track(otherTask);
      plugin.untrack(groupTask);
      check(!running.contains(groupTask) && !first.busy && group.stream().noneMatch(claims::containsKey),
         "untrack did not release all of its own participants");
      check(running.contains(otherTask) && claims.get(separate) == second && second.busy,
         "untracking one task released a different task's player or machine");
      check(!plugin.reservePlayers(third, Set.of(separate)), "remaining running participant was available after unrelated untrack");
      plugin.untrack(otherTask);
      check(running.isEmpty() && claims.isEmpty() && !second.busy, "last untrack did not release its reservation");

      check(plugin.reservePlayers(first, aliceOnly), "stale-untrack fixture reservation rejected");
      GameTask oldTask = task(first, aliceOnly);
      plugin.track(oldTask);
      plugin.untrack(oldTask);
      check(plugin.reservePlayers(second, aliceOnly), "player could not reserve successor pending launch");
      plugin.untrack(oldTask);
      check(claims.get(alice) == second && second.busy, "repeated old-task untrack released successor pending claim");
      GameTask successor = task(second, aliceOnly);
      plugin.track(successor);
      plugin.untrack(oldTask);
      check(running.contains(successor) && claims.get(alice) == second && second.busy,
         "old-task untrack released another task's active claim");
      plugin.untrack(successor);

      check(plugin.reservePlayers(first, aliceOnly), "same-machine successor pending reservation rejected");
      plugin.untrack(oldTask);
      check(claims.get(alice) == first && first.busy, "duplicate old untrack released same-machine pending successor");
      GameTask sameMachineSuccessor = task(first, aliceOnly);
      plugin.track(sameMachineSuccessor);
      plugin.untrack(oldTask);
      check(running.contains(sameMachineSuccessor) && claims.get(alice) == first && first.busy,
         "duplicate old untrack released same-machine active successor");
      plugin.untrack(sameMachineSuccessor);
      check(claims.isEmpty() && !first.busy, "same-machine successor cleanup failed");

      check(plugin.reservePlayers(first, aliceOnly), "epoch fixture pending reservation rejected");
      MachineRef pendingEpoch = MachineRef.capture(first);
      first.renewToken();
      check(!pendingEpoch.token().equals(first.token()) && claims.get(alice) == first && first.busy,
         "renewing epoch discarded pending launch's reservation");
      check(!plugin.reservePlayers(second, aliceOnly), "renewing epoch let another machine steal pending player");
      check(!plugin.reservePlayers(first, bobOnly), "renewing epoch let same machine admit another pending launch");
      first.busy = false; // Simulate visual reload resetting busy before the provider callback returns.
      check(!plugin.reservePlayers(first, bobOnly), "pending machine claim was ignored when busy was reset by reload");
      check(claims.size() == 1 && claims.get(alice) == first && !claims.containsKey(bob),
         "rejected renewed-epoch launch overwrote or leaked pending claims");
      plugin.releasePlayers(first, aliceOnly);
      check(plugin.reservePlayers(first, bobOnly), "original startup release did not permit a renewed-epoch retry");
      plugin.releasePlayers(first, bobOnly);

      check(!plugin.reservePlayers(first, Set.of()), "empty participant group reserved a machine");
      field(plugin.getClass(), "acceptingGames").setBoolean(plugin, false);
      check(!plugin.reservePlayers(first, aliceOnly) && !first.busy && claims.isEmpty(), "reload/stop gate accepted a reservation");
      field(plugin.getClass(), "acceptingGames").setBoolean(plugin, true);
      check(running.isEmpty() && claims.isEmpty() && !first.busy && !second.busy && !third.busy,
         "reservation checks leaked state into remaining lifecycle tests");
   }

   private static void lifecycleLock(com.minevegascasino.plugin.MineVegasCasinoPlugin plugin,
                                     Map<String, Machine> registry) throws Exception {
      Machine machine = machine("lifecycle-lock");
      registry.put(machine.name, machine);
      Object marker = new Object();
      check(machine.withLifecycleLock(() -> {
         check(Thread.holdsLock(machine), "lifecycle operation lost the intrinsic machine monitor");
         UUID token = machine.token();
         machine.renewToken();
         check(!token.equals(machine.token()), "renewToken was not reentrant inside lifecycle operation");
         return machine.withLifecycleLock(() -> marker);
      }) == marker, "lifecycle operation changed return identity or reentrancy");
      check(machine.withLifecycleLock(() -> null) == null, "lifecycle operation changed null return");
      RuntimeException failure = new IllegalStateException("lifecycle fixture");
      try {
         machine.withLifecycleLock(() -> { throw failure; });
         throw new AssertionError("lifecycle operation swallowed exception");
      } catch (RuntimeException observed) {
         check(observed == failure, "lifecycle operation wrapped or replaced exception");
      }

      var entered = new java.util.concurrent.CountDownLatch(1);
      var release = new java.util.concurrent.CountDownLatch(1);
      var waiting = new java.util.concurrent.CountDownLatch(5);
      var threads = new java.util.concurrent.CopyOnWriteArrayList<Thread>();
      var executor = java.util.concurrent.Executors.newFixedThreadPool(7);
      try {
         var holder = executor.submit(() -> machine.withLifecycleLock(() -> {
            entered.countDown();
            await(release);
            return marker;
         }));
         check(entered.await(5, java.util.concurrent.TimeUnit.SECONDS), "lifecycle holder never entered");
         machine.busy = true; // Real poker startup must wait for the same machine monitor before rejecting busy.
         java.util.function.Supplier<Boolean> contender = () -> {
            threads.add(Thread.currentThread());
            waiting.countDown();
            return machine.withLifecycleLock(() -> Thread.holdsLock(machine));
         };
         var operation = executor.submit(contender::get);
         var retirement = executor.submit(() -> {
            threads.add(Thread.currentThread()); waiting.countDown();
            return machine.retire();
         });
         var renewal = executor.submit(() -> {
            threads.add(Thread.currentThread()); waiting.countDown();
            machine.renewToken();
         });
         var legacy = executor.submit(() -> {
            threads.add(Thread.currentThread()); waiting.countDown();
            synchronized (machine) { return true; }
         });
         var startup = executor.submit(() -> {
            threads.add(Thread.currentThread()); waiting.countDown();
            return com.minevegascasino.plugin.games.poker.PokerRound.start(plugin, machine, 1, java.util.List.of());
         });
         check(waiting.await(5, java.util.concurrent.TimeUnit.SECONDS), "lifecycle contenders never started");
         long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
         while (threads.stream().anyMatch(thread -> thread.getState() != Thread.State.BLOCKED) && System.nanoTime() < deadline) {
            Thread.onSpinWait();
         }
         check(threads.stream().allMatch(thread -> thread.getState() == Thread.State.BLOCKED),
            "same-machine operation, retirement, renewal, legacy monitor or poker startup escaped lifecycle lock");
         check(!operation.isDone() && !retirement.isDone() && !renewal.isDone() && !legacy.isDone() && !startup.isDone(),
            "same-machine critical section ran before lifecycle holder released");
         Machine other = machine("independent-lifecycle");
         var independent = executor.submit(() -> other.withLifecycleLock(() -> Thread.holdsLock(other) && !Thread.holdsLock(machine)));
         check(independent.get(3, java.util.concurrent.TimeUnit.SECONDS),
            "different machine was globally serialized or acquired the first monitor");
         release.countDown();
         check(holder.get(5, java.util.concurrent.TimeUnit.SECONDS) == marker, "held operation changed return value");
         check(operation.get(5, java.util.concurrent.TimeUnit.SECONDS) && retirement.get(5, java.util.concurrent.TimeUnit.SECONDS)
            && legacy.get(5, java.util.concurrent.TimeUnit.SECONDS), "serialized lifecycle operation did not finish");
         renewal.get(5, java.util.concurrent.TimeUnit.SECONDS);
         check(!startup.get(5, java.util.concurrent.TimeUnit.SECONDS), "busy or retired poker machine started");
         check(machine.retired(), "serialized retirement did not persist");
      } finally {
         release.countDown();
         executor.shutdownNow();
         check(executor.awaitTermination(5, java.util.concurrent.TimeUnit.SECONDS), "lifecycle workers leaked");
      }
      Machine reentrant = machine("retire-reentrant");
      check(reentrant.withLifecycleLock(reentrant::retire) && reentrant.retired(), "retire was not reentrant");
   }

   private static void await(java.util.concurrent.CountDownLatch latch) {
      try {
         if (!latch.await(15, java.util.concurrent.TimeUnit.SECONDS)) throw new AssertionError("lifecycle release timed out");
      } catch (InterruptedException ex) {
         Thread.currentThread().interrupt();
         throw new AssertionError("lifecycle worker interrupted", ex);
      }
   }

   private static GameTask task(Machine machine, Set<UUID> participants) {
      return new GameTask() {
         public Machine machine() { return machine; }
         public UUID playerId() { return participants.stream().findFirst().orElse(null); }
         public Set<UUID> participantIds() { return participants; }
         public void abort() {}
      };
   }

   private static Machine machine(String name) { return new Machine(Machine.Kind.SLOT, name, "world", 0, 64, 0, 0); }
   private static void check(boolean condition, String message) { checks++; if (!condition) throw new AssertionError(message); }
   private static Field field(Class<?> type, String name) throws Exception { Field field = type.getDeclaredField(name); field.setAccessible(true); return field; }
   private static sun.misc.Unsafe allocator() throws Exception { return (sun.misc.Unsafe) field(sun.misc.Unsafe.class, "theUnsafe").get(null); }
}
