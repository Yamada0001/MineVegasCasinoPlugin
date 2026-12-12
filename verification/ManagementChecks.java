import com.minevegascasino.plugin.command.AdminPanel;
import com.minevegascasino.plugin.command.HelpLinks;
import com.minevegascasino.plugin.command.SlotCommands;
import com.minevegascasino.plugin.games.poker.BettingRound;
import com.minevegascasino.plugin.games.poker.PokerLobby;
import com.minevegascasino.plugin.i18n.LanguageFiles;
import com.minevegascasino.plugin.machine.Machine;
import com.minevegascasino.plugin.machine.Payouts;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.entity.Player;

/** Serverless tests of actual policies/state. Not a live Minecraft/Folia UI test. */
public final class ManagementChecks {
    private static int checks;
    public static void main(String[] args) throws Exception {
        languageMigration();
        payouts();
        seats();
        concurrentLobbyVersion();
        betting();
        bettingConservation();
        panelSessions();
        helpAndPermissions();
        arcadeFunding();
        arcadeFeedback();
        arcadeCompletion();
        System.out.println("ManagementChecks: " + checks + " migration, permissions, seating and betting checks passed");
    }

    private static void languageMigration() throws Exception {
        Path folder = Files.createTempDirectory("casino-language-checks-");
        try {
            Files.createDirectories(folder.resolve("lang/zh_CN"));
            Files.writeString(folder.resolve("lang/zh_CN.yml"), "messages:\n  prefix: 'Old language prefix'\ncommand:\n  help:\n    bet: 'My custom help'\n", StandardCharsets.UTF_8);
            Files.writeString(folder.resolve("lang/zh_CN/commands.yml"), "command:\n  help:\n    bet: 'New module wins'\n", StandardCharsets.UTF_8);
            LanguageFiles.prepare(folder, "zh_CN", "Custom config prefix");
            check(Files.exists(folder.resolve("lang/zh_CN.yml.pre-modules.bak")), "Old language backup missing");
            check(LanguageFiles.readFile(folder.resolve("lang/zh_CN.yml")).get("messages.prefix").equals("Custom config prefix"), "Config prefix was not migrated");
            check(LanguageFiles.readFile(folder.resolve("lang/zh_CN/commands.yml")).get("command.help.bet").equals("New module wins"), "Custom module overwritten");
            Files.writeString(folder.resolve("lang/zh_CN.yml"), "prefix: 'New easy prefix'\n", StandardCharsets.UTF_8);
            LanguageFiles.prepare(folder, "zh_CN", "Custom config prefix");
            check(LanguageFiles.readFile(folder.resolve("lang/zh_CN.yml")).get("messages.prefix").equals("New easy prefix"), "Legacy prefix keeps overriding the new main file");
            for (String resource : LanguageFiles.resources("zh_CN")) check(Files.isRegularFile(folder.resolve(resource)), "Missing module " + resource);
            var values = new java.util.HashMap<String, String>();
            for (String resource : LanguageFiles.resources("zh_CN")) LanguageFiles.merge(values, LanguageFiles.readFile(folder.resolve(resource)), resource);
            check(values.size() > 800, "Split modules lost keys");
            boolean duplicate = false;
            try { LanguageFiles.merge(values, Map.of("messages.prefix", "duplicate"), "fixture"); } catch (IllegalStateException ex) { duplicate = true; }
            check(duplicate, "Duplicate keys were silently accepted");
            Path corrupt = folder.resolve("lang/zh_CN/shop.yml");
            Files.writeString(corrupt, "bad: [unterminated", StandardCharsets.UTF_8);
            boolean failed = false;
            try { LanguageFiles.prepare(folder, "zh_CN", null); } catch (org.bukkit.configuration.InvalidConfigurationException ex) { failed = true; }
            check(failed && Files.readString(corrupt).equals("bad: [unterminated"), "Invalid module was overwritten");
        } finally {
            try (var files = Files.walk(folder)) {
                for (Path path : files.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
    }

    private static void payouts() {
        for (double factor : new double[]{0, 0.5, 1, 1.5, 100}) {
            check(Payouts.scale(101, factor) == BigDecimal.valueOf(101).multiply(BigDecimal.valueOf(factor)).setScale(0, java.math.RoundingMode.HALF_UP).longValueExact(), "Payout rounding differs");
        }
        check(Payouts.scale(0, 100) == 0 && Payouts.scale(100, 0) == 0, "Zero coefficient handling");
        check(Payouts.withReturnedStake(100, 100, 100) == 100, "Push multiplied the refunded stake");
        check(Payouts.withReturnedStake(150, 100, 2) == 200, "Dealer nonqualification multiplied the returned stake");
        check(Payouts.withReturnedStake(150, 100, 0) == 100, "Zero payout coefficient destroyed a returned stake");
        for (double invalid : new double[]{-1, 100.01, Double.NaN, Double.POSITIVE_INFINITY}) {
            boolean rejected = false; try { Payouts.validate(invalid); } catch (IllegalArgumentException ex) { rejected = true; }
            check(rejected, "Invalid coefficient accepted");
        }
        boolean overflow = false; try { Payouts.scale(Long.MAX_VALUE, 100); } catch (ArithmeticException ex) { overflow = true; }
        check(overflow, "Payout overflow silently saturated");
        Machine machine = new Machine(Machine.Kind.SLOT, "test", "world", 0, 0, 0, 0);
        check(machine.payoutFactor() == 1, "Old machine default changed");
        machine.payoutFactor(2); check(machine.payoutFactor() == 2, "Machine coefficient update");
    }

    private static void arcadeFunding() throws Exception {
        for (int missing : new int[]{0, 1}) {
            try (ArcadeFixture fixture = new ArcadeFixture(2, true)) {
                fixture.players.remove(fixture.seats.get(missing).id());
                fixture.begin();
                check(fixture.closed() && !fixture.plugin.taskActive(fixture.round), "Missing player did not immediately close and untrack funding");
                check(fixture.charges == 0 && fixture.refunds == 0 && fixture.timerCancelled,
                    "Missing player charged money or retained funding timer");
                check(fixture.callbacks.size() == missing, "Missing player or a later seat was scheduled for validation");
                fixture.confirm(1, true); fixture.confirm(0, true);
                check(fixture.charges == 0, "Late confirmations restarted missing-player game");
            }
        }
        try (ArcadeFixture fixture = new ArcadeFixture(3, true)) {
            fixture.begin();
            fixture.confirm(2, true); fixture.confirm(2, false); fixture.confirm(0, true);
            check(fixture.charges == 0 && fixture.funding() && !fixture.closed(), "Partial or duplicate confirmations funded early");
            fixture.confirm(1, true);
            check(fixture.charges == 3 && !fixture.funding() && !fixture.closed(), "Out-of-order confirmations did not fund exactly once");
            fixture.confirm(0, true); fixture.confirm(1, false); fixture.confirm(2, true);
            check(fixture.charges == 3 && !fixture.closed(), "Duplicate confirmations charged again or aborted an already-funded game");
            fixture.round.abort(); fixture.round.abort();
            check(fixture.refunds == 3 && fixture.timerCancelled, "Funded cancellation did not refund exactly once per seat");
        }
        try (ArcadeFixture fixture = new ArcadeFixture(3, true)) {
            fixture.begin(); fixture.confirm(2, true); fixture.confirm(1, false); fixture.confirm(0, true);
            check(fixture.closed() && fixture.charges == 0, "Failed eligibility confirmation did not stop uncharged funding");
        }
        try (ArcadeFixture fixture = new ArcadeFixture(2, true)) {
            fixture.begin();
            for (int tick = 0; tick < 39; tick++) fixture.round.run();
            check(!fixture.closed() && fixture.charges == 0, "Funding timed out before 200 ticks");
            fixture.round.run(); fixture.confirm(0, true); fixture.confirm(1, true);
            check(fixture.closed() && fixture.charges == 0 && fixture.timerCancelled, "Funding timeout allowed a late debit or retained its timer");
        }
        try (ArcadeFixture fixture = new ArcadeFixture(1, false)) {
            var executor = java.util.concurrent.Executors.newSingleThreadExecutor();
            var started = new java.util.concurrent.CountDownLatch(1);
            var worker = new java.util.concurrent.atomic.AtomicReference<Thread>();
            try {
                java.util.concurrent.Future<Boolean> repair;
                synchronized (fixture.round.machine()) {
                    repair = executor.submit(() -> {
                        worker.set(Thread.currentThread()); started.countDown();
                        return fixture.plugin.machines().ensure(fixture.round.machine());
                    });
                    check(started.await(5, java.util.concurrent.TimeUnit.SECONDS), "Repair contender never started");
                    long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
                    while (worker.get().getState() != Thread.State.BLOCKED && !repair.isDone() && System.nanoTime() < deadline) Thread.onSpinWait();
                    check(worker.get().getState() == Thread.State.BLOCKED && !repair.isDone(), "Machine repair escaped the intrinsic lifecycle monitor");
                    fixture.round.machine().retire();
                }
                check(!repair.get(5, java.util.concurrent.TimeUnit.SECONDS), "Waiting repair continued after same-machine retirement");
            } finally {
                executor.shutdownNow();
                check(executor.awaitTermination(5, java.util.concurrent.TimeUnit.SECONDS), "Repair worker leaked");
            }
        }
        try (ArcadeFixture fixture = new ArcadeFixture(1, false)) {
            var outcome = new com.minevegascasino.plugin.games.arcade.core.ArcadeGame.Outcome(List.of(0),
                com.minevegascasino.plugin.games.arcade.core.ArcadeGame.Prize.zero(), List.of(1, 0), "fixture");
            var game = Proxy.newProxyInstance(ManagementChecks.class.getClassLoader(),
                new Class<?>[]{com.minevegascasino.plugin.games.arcade.core.ArcadeGame.class}, (proxy, method, args) -> {
                    if (method.getName().equals("outcome")) return outcome;
                    throw new AssertionError("Unexpected payout game access: " + method.getName());
                });
            field(fixture.round.getClass(), "game").set(fixture.round, game);
            var returns = fixture.round.getClass().getDeclaredMethod("returns"); returns.setAccessible(true);
            check(returns.invoke(fixture.round).equals(List.of(3L)), "Stake 1 times 150 percent times coefficient 2 rounded before final payout");
        }
    }

    private static void arcadeFeedback() throws Exception {
        var lang = com.minevegascasino.plugin.i18n.Lang.class;
        // Assert semantics independently of local/custom translations and preserve the active language.
        Object previous = field(lang, "active").get(null);
        var messages = new java.util.HashMap<String, String>();
        for (String key : List.of("funding", "your-turn", "computer-turn", "player-turn", "choosing", "waiting-computer"))
            messages.put("game.arcade.feedback." + key, key + ":{0}");
        for (String key : List.of("won", "lost", "draw", "winners")) messages.put("game.arcade.outcome." + key, key + ":{0}");
        field(lang, "active").set(null, Map.copyOf(messages));
        try {
            for (Machine.Kind kind : Machine.Kind.values()) if (kind.arcade()) try (ArcadeFixture f = new ArcadeFixture(1, false, kind)) {
                UUID human = f.seats.getFirst().id(), spectator = UUID.randomUUID();
                check(f.view(human).result().startsWith("funding:"), "Funding described as a playable turn");
                f.begin(); f.confirm(0, true);
                int expected = kind == Machine.Kind.PRESSDICE || kind == Machine.Kind.MEMORY || kind == Machine.Kind.VOYAGE ? 2 : 1;
                check(f.view(human).names().size() == expected, "Solo/computer seats confused: " + kind);
                long deadline = field(f.round.getClass(), "deadline").getLong(f.round);
                if (expected == 1) {
                    check(f.view(human).result().startsWith("your-turn:"), "True solo game waits for nonexistent opponent");
                    continue;
                }
                for (int seat : new int[]{0, 1}) {
                    f.game(feedbackState(kind, seat, java.util.Set.of(seat)), null);
                    check(f.view(human).result().startsWith(seat == 0 ? "your-turn:" : kind == Machine.Kind.VOYAGE ? "waiting-computer:" : "computer-turn:"),
                        "Missing viewer-aware turn/computer feedback: " + kind);
                    check(!f.view(spectator).result().startsWith("your-turn:"), "Spectator asked to act");
                }
                f.game(feedbackState(kind, 0, java.util.Set.of(0)), null);
                check(f.view(spectator).result().contains("Funding0"), "Waiting player name is absent");
                for (List<Integer> winners : List.of(List.of(0), List.of(1), List.of(0, 1))) {
                    f.game(feedbackState(kind, 0, java.util.Set.of()),
                        new com.minevegascasino.plugin.games.arcade.core.ArcadeGame.Outcome(winners,
                            com.minevegascasino.plugin.games.arcade.core.ArcadeGame.Prize.zero(), List.of(5, 3), "fixture"));
                    check(f.view(human).result().startsWith(winners.size() > 1 ? "draw:" : winners.contains(0) ? "won:" : "lost:"), "Result did not distinguish win/loss/draw");
                    check(f.view(spectator).result().startsWith("winners:"), "Spectator received a personal result");
                }
                check(field(f.round.getClass(), "deadline").getLong(f.round) == deadline, "Reading feedback changed the action deadline");
            }
            try (ArcadeFixture f = new ArcadeFixture(2, true, Machine.Kind.PRESSDICE)) {
                f.begin(); f.confirm(0, true); f.confirm(1, true);
                f.game(feedbackState(Machine.Kind.PRESSDICE, 1, java.util.Set.of(1)), null);
                check(f.view(f.seats.getFirst().id()).result().equals("player-turn:Funding1"), "Human opponent was described as computer");
                f.game(feedbackState(Machine.Kind.PRESSDICE, 1, java.util.Set.of()),
                    new com.minevegascasino.plugin.games.arcade.core.ArcadeGame.Outcome(List.of(1),
                        com.minevegascasino.plugin.games.arcade.core.ArcadeGame.Prize.zero(), List.of(0, 1), "fixture"));
                check(f.view(f.seats.getFirst().id()).result().equals("lost:Funding1"), "Human winner lost their name");
            }
        } finally { field(lang, "active").set(null, previous); }
    }
    private static com.minevegascasino.plugin.games.arcade.core.ArcadeGame.Snapshot feedbackState(Machine.Kind kind, int seat, java.util.Set<Integer> pending) {
        return new com.minevegascasino.plugin.games.arcade.core.ArcadeGame.Snapshot(1, 1, kind == Machine.Kind.VOYAGE ? -1 : seat, 1,
            false, List.of(0, 0), List.of(), java.util.Set.of(), Map.of("seat0Active", 1L), pending);
    }
    private static void arcadeCompletion() throws Exception {
        // Drive the actual core via ArcadeRound's 5-tick timer: human timeouts and NPC moves,
        // including NPC-only remaining Voyage rounds after the human has docked.
        for (Machine.Kind kind : Machine.Kind.values()) if (kind.arcade()) for (boolean timeout : new boolean[]{false, true}) try (ArcadeFixture f = new ArcadeFixture(1, false, kind)) {
            f.begin(); f.confirm(0, true);
            for (int tick = 0; tick < 10_000 && !f.closed(); tick++) {
                var snapshot = f.view(f.seats.getFirst().id()).snapshot();
                if (!timeout && !snapshot.actions().isEmpty()) {
                    var actions = snapshot.actions();
                    var action = actions.contains(com.minevegascasino.plugin.games.arcade.core.ArcadeGame.Action.CASH_OUT) ? com.minevegascasino.plugin.games.arcade.core.ArcadeGame.Action.CASH_OUT
                        : actions.contains(com.minevegascasino.plugin.games.arcade.core.ArcadeGame.Action.BANK) ? com.minevegascasino.plugin.games.arcade.core.ArcadeGame.Action.BANK
                        : actions.contains(com.minevegascasino.plugin.games.arcade.core.ArcadeGame.Action.DOCK) ? com.minevegascasino.plugin.games.arcade.core.ArcadeGame.Action.DOCK
                        : actions.contains(com.minevegascasino.plugin.games.arcade.core.ArcadeGame.Action.ROLL) ? com.minevegascasino.plugin.games.arcade.core.ArcadeGame.Action.ROLL
                        : com.minevegascasino.plugin.games.arcade.core.ArcadeGame.Action.REVEAL;
                    int choice = action != com.minevegascasino.plugin.games.arcade.core.ArcadeGame.Action.REVEAL ? 0 : snapshot.cells().stream().filter(cell -> !cell.matched()
                        && (kind == Machine.Kind.MEMORY ? cell.index() != snapshot.numbers().getOrDefault("first", -1L) : !cell.revealed()))
                        .mapToInt(com.minevegascasino.plugin.games.arcade.core.ArcadeGame.Cell::index).findFirst().orElse(0);
                    f.act(snapshot.version(), action.name().toLowerCase(java.util.Locale.ROOT).replace('_', '-'), choice);
                } else f.round.run();
            }
            check(f.round.completed() && !f.plugin.taskActive(f.round) && !f.round.machine().busy && f.timerCancelled,
                "Actual normal/timeout/NPC completion failed to close and release: " + kind + "/" + timeout);
            check(f.charges == 1 && f.refunds <= 1 && f.round.machine().totals().spins() == 1, "Completion changed payment/accounting count");
            int callbacks = f.callbacks.size(); f.round.run(); f.round.abort();
            check(f.callbacks.size() == callbacks && f.charges == 1, "Late timer/cancel repeated terminal feedback/payment");
        }
    }

    /** Actual ArcadeRound adapter with an in-memory scheduler/economy, not a live server. */
    private static final class ArcadeFixture implements AutoCloseable {
        final Map<UUID, Player> players = new java.util.HashMap<>();
        final List<com.minevegascasino.plugin.games.arcade.ArcadePayments.Seat> seats = new java.util.ArrayList<>();
        final List<Runnable> callbacks = new java.util.ArrayList<>();
        final com.minevegascasino.plugin.MineVegasCasinoPlugin plugin;
        final com.minevegascasino.plugin.games.arcade.ArcadeRound round;
        final Object previousServer;
        int charges, refunds;
        boolean timerCancelled;

        ArcadeFixture(int count, boolean multiplayer) throws Exception {
            this(count, multiplayer, Machine.Kind.PRESSDICE);
        }
        ArcadeFixture(int count, boolean multiplayer, Machine.Kind kind) throws Exception {
            var unsafe = (sun.misc.Unsafe) field(sun.misc.Unsafe.class, "theUnsafe").get(null);
            plugin = (com.minevegascasino.plugin.MineVegasCasinoPlugin) unsafe.allocateInstance(com.minevegascasino.plugin.MineVegasCasinoPlugin.class);
            var manager = (com.minevegascasino.plugin.machine.MachineManager) unsafe.allocateInstance(com.minevegascasino.plugin.machine.MachineManager.class);
            Machine machine = new Machine(kind, "arcade-funding", "absent-fixture-world", 0, 64, 0, 0);
            machine.busy = true; machine.payoutFactor(2);
            field(manager.getClass(), "machines").set(manager, new java.util.concurrent.ConcurrentHashMap<>(Map.of(machine.name, machine)));
            field(plugin.getClass(), "machines").set(plugin, manager);
            field(plugin.getClass(), "running").set(plugin, java.util.concurrent.ConcurrentHashMap.newKeySet());
            field(plugin.getClass(), "playerClaims").set(plugin, new java.util.concurrent.ConcurrentHashMap<UUID, Machine>());
            var ranking = (com.minevegascasino.plugin.data.Ranking) unsafe.allocateInstance(com.minevegascasino.plugin.data.Ranking.class);
            field(ranking.getClass(), "board").set(ranking, new java.util.concurrent.ConcurrentHashMap<>());
            field(ranking.getClass(), "names").set(ranking, new java.util.concurrent.ConcurrentHashMap<>());
            field(ranking.getClass(), "leaders").set(ranking, new java.util.concurrent.ConcurrentHashMap<>());
            field(plugin.getClass(), "gameResults").set(plugin, new com.minevegascasino.plugin.games.shared.GameResults());
            field(plugin.getClass(), "rank").set(plugin, ranking);
            var economy = (net.milkbowl.vault.economy.Economy) Proxy.newProxyInstance(ManagementChecks.class.getClassLoader(),
                new Class<?>[]{net.milkbowl.vault.economy.Economy.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getBalance" -> 1000.0;
                    case "withdrawPlayer", "depositPlayer" -> {
                        if (method.getName().equals("withdrawPlayer")) charges++; else refunds++;
                        yield new net.milkbowl.vault.economy.EconomyResponse((Double) args[1], 1000,
                            net.milkbowl.vault.economy.EconomyResponse.ResponseType.SUCCESS, null);
                    }
                    default -> throw new AssertionError("Unexpected economy access: " + method.getName());
                });
            var eco = (com.minevegascasino.plugin.economy.Eco) unsafe.allocateInstance(com.minevegascasino.plugin.economy.Eco.class);
            field(eco.getClass(), "econ").set(eco, economy); field(plugin.getClass(), "eco").set(plugin, eco);
            var task = (org.bukkit.scheduler.BukkitTask) Proxy.newProxyInstance(ManagementChecks.class.getClassLoader(),
                new Class<?>[]{org.bukkit.scheduler.BukkitTask.class}, (proxy, method, args) -> {
                    if (method.getName().equals("cancel")) { timerCancelled = true; return null; }
                    throw new AssertionError("Unexpected task access: " + method.getName());
                });
            var scheduler = (org.bukkit.scheduler.BukkitScheduler) Proxy.newProxyInstance(ManagementChecks.class.getClassLoader(),
                new Class<?>[]{org.bukkit.scheduler.BukkitScheduler.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "runTaskTimer", "runTaskLater" -> task;
                    case "runTask" -> { callbacks.add((Runnable) args[1]); yield task; }
                    default -> throw new AssertionError("Unexpected scheduler access: " + method.getName());
                });
            var server = (org.bukkit.Server) Proxy.newProxyInstance(ManagementChecks.class.getClassLoader(),
                new Class<?>[]{org.bukkit.Server.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getWorld" -> null;
                    case "getPlayer", "getOfflinePlayer" -> players.get(args[0]);
                    case "getOnlinePlayers" -> List.of(); // No GUI viewers; validation players are resolved explicitly.
                    case "getScheduler" -> scheduler;
                    case "isPrimaryThread" -> false; // Keep validation callbacks pending so test controls their order.
                    default -> throw new AssertionError("Unexpected server access: " + method.getName());
                });
            field(org.bukkit.plugin.java.JavaPlugin.class, "server").set(plugin, server);
            field(org.bukkit.plugin.java.JavaPlugin.class, "logger").set(plugin, java.util.logging.Logger.getLogger("ArcadeFundingChecks"));
            for (int seat = 0; seat < count; seat++) {
                Player player = player("Funding" + seat, new AtomicBoolean(), new AtomicBoolean());
                players.put(player.getUniqueId(), player);
                seats.add(new com.minevegascasino.plugin.games.arcade.ArcadePayments.Seat(player.getUniqueId(), player.getName()));
            }
            var config = new com.minevegascasino.plugin.games.arcade.ArcadeConfig(true, 30, 150, 80,
                com.minevegascasino.plugin.games.arcade.core.Rules.defaults());
            var service = (com.minevegascasino.plugin.games.arcade.ArcadeService) unsafe.allocateInstance(com.minevegascasino.plugin.games.arcade.ArcadeService.class);
            field(service.getClass(), "plugin").set(service, plugin); field(service.getClass(), "config").set(service, config);
            field(service.getClass(), "views").set(service, new com.minevegascasino.plugin.games.arcade.ViewTickets());
            field(service.getClass(), "tables").set(service, new java.util.concurrent.ConcurrentHashMap<>());
            Class<?> tableType = Class.forName("com.minevegascasino.plugin.games.arcade.ArcadeService$Table");
            var tableConstructor = tableType.getDeclaredConstructor(Machine.class, int.class); tableConstructor.setAccessible(true);
            Object table = tableConstructor.newInstance(machine, 1);
            var constructor = com.minevegascasino.plugin.games.arcade.ArcadeRound.class.getDeclaredConstructor(service.getClass(), tableType,
                List.class, boolean.class, int.class, config.getClass(), long.class);
            constructor.setAccessible(true);
            round = (com.minevegascasino.plugin.games.arcade.ArcadeRound) constructor.newInstance(service, table, seats, multiplayer, 0, config, 1L);
            field(tableType, "round").set(table, round); plugin.track(round);
            previousServer = field(org.bukkit.Bukkit.class, "server").get(null);
            field(org.bukkit.Bukkit.class, "server").set(null, server);
        }

        void begin() throws Exception {
            var method = round.getClass().getDeclaredMethod("begin"); method.setAccessible(true); method.invoke(round);
        }
        void confirm(int seat, boolean valid) throws Exception {
            var method = round.getClass().getDeclaredMethod("confirm", int.class, boolean.class); method.setAccessible(true); method.invoke(round, seat, valid);
        }
        void act(long version, String action, int choice) throws Exception {
            var method = round.getClass().getDeclaredMethod("act", UUID.class, long.class, com.minevegascasino.plugin.games.arcade.ArcadeGui.Button.class);
            method.setAccessible(true); method.invoke(round, seats.getFirst().id(), version, new com.minevegascasino.plugin.games.arcade.ArcadeGui.Button(action, choice));
        }
        com.minevegascasino.plugin.games.arcade.ArcadeService.RoundView view(UUID viewer) throws Exception {
            var method = round.getClass().getDeclaredMethod("view", UUID.class); method.setAccessible(true);
            return (com.minevegascasino.plugin.games.arcade.ArcadeService.RoundView) method.invoke(round, viewer);
        }
        void game(com.minevegascasino.plugin.games.arcade.core.ArcadeGame.Snapshot snapshot,
                  com.minevegascasino.plugin.games.arcade.core.ArcadeGame.Outcome outcome) throws Exception {
            Object game = Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{com.minevegascasino.plugin.games.arcade.core.ArcadeGame.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "snapshot" -> snapshot;
                    case "outcome" -> outcome;
                    default -> throw new AssertionError("Unexpected feedback game access: " + method.getName());
                });
            field(round.getClass(), "game").set(round, game);
        }
        boolean closed() throws Exception { return field(round.getClass(), "closed").getBoolean(round); }
        boolean funding() throws Exception { return field(round.getClass(), "funding").getBoolean(round); }
        @Override public void close() throws Exception { field(org.bukkit.Bukkit.class, "server").set(null, previousServer); }
    }

    private static java.lang.reflect.Field field(Class<?> type, String name) throws Exception {
        var field = type.getDeclaredField(name); field.setAccessible(true); return field;
    }

    private static Player player(String name, AtomicBoolean admin, AtomicBoolean panel) {
        UUID id = UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8));
        return (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class}, (proxy, method, args) -> switch (method.getName()) {
            case "getUniqueId" -> id;
            case "getName" -> name;
            case "isOnline", "isValid" -> true;
            case "hasPermission" -> args[0].equals(SlotCommands.ADMIN_PERMISSION) ? admin.get() : args[0].equals(SlotCommands.PANEL_PERMISSION) && panel.get();
            case "equals" -> proxy == args[0];
            case "hashCode" -> System.identityHashCode(proxy);
            case "toString" -> name;
            default -> throw new AssertionError("Unexpected player access: " + method.getName());
        });
    }

    private static void seats() {
        Player a = player("Alice", new AtomicBoolean(), new AtomicBoolean());
        Player b = player("Bob", new AtomicBoolean(), new AtomicBoolean());
        Player c = player("Carol", new AtomicBoolean(), new AtomicBoolean());
        var lobby = new PokerLobby(new Machine(Machine.Kind.POKER, "table", "world", 0, 0, 0, 0), 50);
        check(lobby.sitAt(a, 2) == 2 && lobby.isHost(a.getUniqueId()), "Explicit seat/host ignored");
        check(lobby.sitAt(b, 0) == 0 && lobby.isHost(a.getUniqueId()), "Lowest seat stole hosting");
        check(lobby.sitAt(a, 1) == 1 && lobby.seat(2) == null && lobby.count() == 2, "Moving left duplicate seat");
        check(lobby.isHost(a.getUniqueId()), "Changing seat transferred host");
        check(lobby.sitAt(c, 1) == -1 && lobby.count() == 2, "Occupied seat overwritten");
        lobby.leave(a.getUniqueId()); check(lobby.isHost(b.getUniqueId()), "Host not reassigned to remaining player");
        lobby.clear(); check(lobby.host() == null && lobby.count() == 0, "Previous round lobby identity survived clear");
        check(lobby.sitAt(c, 1) == 1 && lobby.isHost(c.getUniqueId()), "Second-round host stale");
        check(lobby.sitAt(a, 0) == 0 && lobby.seatOf(a.getUniqueId()) == 0, "Second-round seat stale");
    }

    private static void concurrentLobbyVersion() throws Exception {
        var lobby = new PokerLobby(new Machine(Machine.Kind.POKER, "concurrent", "world", 0, 0, 0, 0), 50);
        Player player = player("Concurrent", new AtomicBoolean(), new AtomicBoolean());
        var version = PokerLobby.class.getDeclaredField("version");
        version.setAccessible(true);
        long before = version.getLong(lobby);
        int iterations = 10_000;
        var start = new java.util.concurrent.CountDownLatch(1);
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var antes = pool.submit(() -> {
                start.await();
                for (int i = 0; i < iterations; i++) lobby.ante(100 + i);
                return null;
            });
            var seats = pool.submit(() -> {
                start.await();
                for (int i = 0; i < iterations; i++) lobby.sitAt(player, i % PokerLobby.SEATS);
                return null;
            });
            start.countDown();
            antes.get();
            seats.get();
        }
        check(version.getLong(lobby) == before + 2L * iterations, "Concurrent ante/seat updates lost a lobby version increment");
        check(lobby.ante() == 100 + iterations - 1 && lobby.count() == 1, "Concurrent lobby state was not preserved");
    }
    private static void betting() {
        for (long pot : new long[]{0, 1, 5, 101, BettingRound.MAX_STREET_BET * 9, Long.MAX_VALUE}) {
            long actual = java.util.Arrays.stream(com.minevegascasino.plugin.games.poker.PokerTable.multiPayout(pot, 3)).sum();
            long expected = BigDecimal.valueOf(pot).multiply(new BigDecimal("0.8")).setScale(0, java.math.RoundingMode.DOWN).longValueExact();
            check(actual == expected, "Large pot rake rounding lost coins");
        }
        BettingRound round = new BettingRound(3, 10);
        check(round.current() == 0 && round.callCost(0) == 0, "First player cannot check");
        long oldToken = round.version();
        check(round.raiseCost(0, 10) == 10, "First raise cost"); round.raise(0, 10);
        check(round.current() == 1 && round.callCost(1) == 10, "Next player was not asked to respond");
        check(round.raiseCost(1, 10) == 20, "Re-raise must include call difference"); round.raise(1, 10);
        round.call(2); check(round.current() == 0 && round.callCost(0) == 10, "Earlier raiser did not get another response");
        round.raise(0, 20); check(round.current() == 1 && round.minimumRaise() == 20, "Continuous raise did not reopen action");
        round.call(1); round.call(2); check(round.complete(), "Matched players did not close the street");
        check(!round.acting(0, oldToken), "Old GUI turn token remains valid");
        round.startStreet(); check(round.current() == 0 && round.target() == 0 && round.callCost(0) == 0, "Street contribution not reset");
        round.call(0); round.call(1); round.raise(2, 10);
        check(round.current() == 0 && !round.complete(), "Last-seat raise incorrectly ended bidding");
        round.fold(0); check(round.current() == 1, "Fold failed to advance"); round.call(1); check(round.complete(), "Heads-up response failed");
        round.startStreet(); check(round.current() == 1, "Folded seat re-entered the next street");
        long token = round.version(); long target = round.target();
        round.raiseCost(1, 10); check(round.version() == token && round.target() == target, "Quote debited/mutated before payment");
        boolean rejected = false; try { round.raise(1, 1); } catch (IllegalArgumentException ex) { rejected = true; }
        check(rejected && round.version() == token, "Rejected raise advanced the action");
        round.fold(1); check(round.complete() && round.alive() == 1, "One remaining player did not end the street");
        var cap = new BettingRound(2, 10); cap.raise(0, BettingRound.MAX_STREET_BET);
        rejected = false; try { cap.raiseCost(1, BettingRound.MAX_STREET_BET); } catch (IllegalArgumentException ex) { rejected = true; }
        check(rejected, "Street maximum overflow not rejected");
    }

    private static void bettingConservation() {
        for (int players : new int[]{2, 3}) {
            for (int seed = 0; seed < 50; seed++) {
                var random = new java.util.Random(seed);
                var state = new BettingRound(players, 10);
                long[] balances = new long[players];
                java.util.Arrays.fill(balances, 1000);
                long pot = 10L * players;
                for (int index = 0; index < players; index++) balances[index] -= 10;
                for (int street = 0; street < 3 && state.alive() > 1; street++) {
                    if (street > 0) state.startStreet();
                    int actions = 0;
                    while (!state.complete()) {
                        check(actions < 100, "Betting failed to terminate");
                        int actor = state.current();
                        long token = state.version();
                        boolean raise = actions++ < 12 && random.nextBoolean();
                        long cost = raise ? state.raiseCost(actor, state.minimumRaise()) : state.callCost(actor);
                        if (cost > balances[actor]) {
                            check(state.version() == token, "An unaffordable quote mutated state");
                            state.fold(actor);
                        } else {
                            balances[actor] -= cost;
                            pot += cost;
                            if (raise) state.raise(actor, state.minimumRaise()); else state.call(actor);
                        }
                        check(!state.acting(actor, token), "A successful action left its old token valid");
                        check(java.util.Arrays.stream(balances).sum() + pot == 1000L * players, "Money was created or lost during repeated raises");
                    }
                }
                long[] payout = com.minevegascasino.plugin.games.poker.PokerTable.multiPayout(pot, Math.max(1, state.alive()));
                long paid = java.util.Arrays.stream(payout).sum();
                check(paid <= pot && paid == (long)Math.floor(pot * 0.8), "Multiplayer payout/rake changed");
                check(java.util.Arrays.stream(balances).sum() + paid + (pot - paid) == 1000L * players, "Settlement does not conserve stakes plus rake");
            }
        }
    }

    private static void panelSessions() throws Exception {
        var type = Class.forName("com.minevegascasino.plugin.command.AdminPanel$View");
        var constructor = type.getDeclaredConstructor(UUID.class, long.class);
        constructor.setAccessible(true);
        var current = type.getDeclaredMethod("current"); current.setAccessible(true);
        var field = AdminPanel.class.getDeclaredField("SESSIONS"); field.setAccessible(true);
        @SuppressWarnings("unchecked")
        var sessions = (Map<UUID, Long>) field.get(null);
        UUID owner = UUID.randomUUID();
        Object first = constructor.newInstance(owner, 1L);
        sessions.put(owner, 1L);
        check((boolean)current.invoke(first), "New view session is invalid");
        sessions.put(owner, 2L);
        check(!(boolean)current.invoke(first), "Old panel or chat callback remains current");
        Object second = constructor.newInstance(owner, 2L);
        check((boolean)current.invoke(second), "Replacement session not active");
        AdminPanel.invalidate();
        check(!(boolean)current.invoke(second), "Reload left panel callbacks authorized");
    }

    private static void helpAndPermissions() {
        var line = HelpLinks.line("command.help.admin-delete", "/slot 管理 删除 ");
        check(line.clickEvent() != null && line.clickEvent().action() == ClickEvent.Action.SUGGEST_COMMAND, "Help executes instead of suggesting");
        check(line.hoverEvent() != null && line.clickEvent().payload() instanceof ClickEvent.Payload.Text text && text.value().equals("/slot 管理 删除 "), "Help lacks hover/argument prompt");
        var admin = new AtomicBoolean(true); var panel = new AtomicBoolean(false);
        Player player = player("Manager", admin, panel);
        check(!AdminPanel.permitted(player), "Admin without panel permission opened GUI");
        panel.set(true); check(AdminPanel.permitted(player), "Explicit panel grant denied");
        admin.set(false); check(!AdminPanel.permitted(player), "Panel permission bypassed management rights");
        admin.set(true); panel.set(false); check(!AdminPanel.permitted(player), "Revoked panel permission still authorized");
        var access = new SlotCommands.Access(true, false, true, false);
        var names = SlotCommands.complete(new String[]{"管理", "创建", ""}, access, List::<String>of, List::<String>of, () -> List.of("新机台"));
        check(names.equals(List.of("新机台2")), "Creation does not suggest a unique valid name");
        check(SlotCommands.resolve(new String[]{"管理", "倍率", "table"}) == SlotCommands.Action.FACTOR, "Coefficient routing failed");
    }

    private static void check(boolean condition, String message) { checks++; if (!condition) throw new AssertionError(message); }
}
