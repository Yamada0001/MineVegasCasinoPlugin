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
