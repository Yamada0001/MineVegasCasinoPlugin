import com.minevegascasino.plugin.MineVegasCasinoPlugin;
import com.minevegascasino.plugin.command.SlotCommands;
import com.minevegascasino.plugin.config.SlotConfig;
import com.minevegascasino.plugin.economy.Eco;
import com.minevegascasino.plugin.games.arcade.ArcadeGui;
import com.minevegascasino.plugin.games.arcade.ArcadeService;
import com.minevegascasino.plugin.data.Ranking;
import com.minevegascasino.plugin.games.blackjack.BlackjackTask;
import com.minevegascasino.plugin.games.poker.PokerRound;
import com.minevegascasino.plugin.games.poker.PokerTask;
import com.minevegascasino.plugin.games.poker.PokerTable;
import com.minevegascasino.plugin.i18n.Lang;
import com.minevegascasino.plugin.i18n.Msg;
import com.minevegascasino.plugin.machine.Machine;
import com.minevegascasino.plugin.machine.MachineManager;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;
import net.kyori.adventure.text.Component;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.Keyed;
import org.bukkit.Location;
import org.bukkit.Registry;
import org.bukkit.Server;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;

/** Serverless checks of historical bugs. Run in a dedicated JVM, like the other verification mains. */
public final class HistoryProperties {
    private static int checks;

    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory(Path.of("target"), "history-");
        var server = field(Bukkit.class, "server");
        var language = field(Lang.class, "active");
        Object oldServer = server.get(null), oldLanguage = language.get(null);
        try {
            installSounds();
            Files.writeString(dir.resolve("games.yml"), "visuals.models: false\n");
            rankings(dir);
            lobby(dir);
            poker(dir);
            languageAndActions(dir);
            presentation(dir);
            hitboxRecovery(dir);
            sicbo(dir);
            System.out.println("HistoryProperties: " + checks + " checks passed");
        } finally {
            server.set(null, oldServer);
            language.set(null, oldLanguage);
            Files.deleteIfExists(dir.resolve("players.yml"));
            Files.deleteIfExists(dir.resolve("games.yml"));
            Files.delete(dir);
        }
    }

    // Paper initializes all Sound constants on first use. Supply inert values only in this test JVM.
    private static void installSounds() throws Exception {
        Path classes = Path.of(HistoryProperties.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        Path meta = classes.resolve("META-INF"), services = meta.resolve("services");
        boolean makeMeta = !Files.exists(meta), makeServices = !Files.exists(services);
        Files.createDirectories(services);
        Path provider = Files.createFile(services.resolve(RegistryAccess.class.getName()));
        try {
            Files.writeString(provider, Sounds.class.getName());
            RegistryAccess.registryAccess();
        } finally {
            Files.delete(provider);
            if (makeServices) Files.delete(services);
            if (makeMeta) Files.delete(meta);
        }
    }

    public static final class Sounds implements RegistryAccess {
        @Override @SuppressWarnings("removal") // Still abstract in the Paper SPI.
        public <T extends Keyed> Registry<T> getRegistry(Class<T> type) { return registry(); }
        public <T extends Keyed> Registry<T> getRegistry(RegistryKey<T> key) { return registry(); }
        @SuppressWarnings("unchecked")
        private static <T extends Keyed> Registry<T> registry() {
            return proxy(Registry.class, (p, method, args) -> switch (method.getName()) {
                case "get", "getOrThrow" -> proxy(Sound.class, (sound, call, values) -> args[0]);
                default -> throw new AssertionError(method);
            });
        }
    }

    private static final class Captured extends RuntimeException {
        final ArcadeGui.Holder holder;
        Captured(ArcadeGui.Holder holder) { this.holder = holder; }
    }

    private static final class Fixture {
        final MineVegasCasinoPlugin plugin = allocate(MineVegasCasinoPlugin.class);
        final Map<String, Machine> registry = new ConcurrentHashMap<>();
        final Map<UUID, Player> players = new HashMap<>();
        final List<String> messages = new ArrayList<>();
        final ArrayDeque<Runnable> queue = new ArrayDeque<>(), saves = new ArrayDeque<>();
        final ArcadeService service;
        final World world = proxy(World.class, (p, method, args) -> switch (method.getName()) {
            case "playSound" -> null;
            case "getName" -> "history";
            case "isChunkLoaded" -> false;
            case "equals" -> p == args[0];
            case "hashCode" -> 1;
            default -> throw new AssertionError(method);
        });

        Fixture(Path dir) throws Exception {
            BukkitTask task = proxy(BukkitTask.class, (p, method, args) -> null);
            BukkitScheduler scheduler = proxy(BukkitScheduler.class, (p, method, args) -> {
                switch (method.getName()) {
                    case "runTask" -> queue.add((Runnable) args[1]);
                    case "runTaskLater" -> saves.add((Runnable) args[1]);
                    case "runTaskTimer" -> { } // Tests drive ticks directly.
                    default -> throw new AssertionError(method);
                }
                return task;
            });
            Server server = proxy(Server.class, (p, method, args) -> switch (method.getName()) {
                case "getScheduler" -> scheduler;
                case "isPrimaryThread" -> false;
                case "getPlayer" -> players.get(args[0]);
                case "getWorld" -> world;
                case "getOnlinePlayers" -> List.of();
                // Capture the composed menu before Bukkit tries to manufacture real ItemStacks.
                case "createInventory" -> throw new Captured((ArcadeGui.Holder) args[0]);
                default -> throw new AssertionError(method);
            });
            field(Bukkit.class, "server").set(null, server);
            field(JavaPlugin.class, "server").set(plugin, server);
            field(JavaPlugin.class, "dataFolder").set(plugin, dir.toFile());
            field(JavaPlugin.class, "logger").set(plugin, Logger.getLogger("HistoryProperties"));
            MachineManager manager = allocate(MachineManager.class);
            set(manager, "machines", registry);
            set(manager, "plugin", plugin);
            set(plugin, "machines", manager);
            set(plugin, "running", ConcurrentHashMap.newKeySet());
            set(plugin, "gameResults", new com.minevegascasino.plugin.games.shared.GameResults());
            set(plugin, "acceptingGames", true);
            set(plugin, "config", new SlotConfig());
            plugin.cfg().rankNoData = "No bets";
            set(plugin, "msg", new Msg(""));
            set(plugin, "betsFile", dir.resolve("players.yml").toFile());
            for (String name : List.of("bets", "colors", "lanes", "sicboPicks", "playerClaims")) {
                set(plugin, name, new ConcurrentHashMap<>());
            }
            set(plugin, "rank", new Ranking(plugin));
            Eco eco = allocate(Eco.class);
            set(eco, "econ", proxy(Economy.class, (p, method, args) -> {
                if (method.getName().equals("getBalance")) return 1000.0;
                throw new AssertionError(method);
            }));
            set(plugin, "eco", eco);
            service = new ArcadeService(plugin);
        }

        Player player(int index) {
            return players.computeIfAbsent(new UUID(0, index), id -> proxy(Player.class, (p, method, args) -> switch (method.getName()) {
                case "getUniqueId" -> id;
                case "getName" -> "Seat" + index;
                case "isOnline", "isValid", "hasPermission" -> true;
                case "getWorld" -> world;
                case "getLocation", "getEyeLocation" -> new Location(world, .5, 65, .5);
                case "getX", "getZ" -> .5;
                case "playSound" -> null;
                case "sendMessage" -> { messages.add(Msg.plain(Msg.legacy((Component) args[0]))); yield null; }
                default -> throw new AssertionError(method);
            }));
        }

        Machine machine(Machine.Kind kind) {
            Machine machine = new Machine(kind, kind.key(), "history", 0, 64, 0, 0);
            registry.put(machine.name, machine);
            return machine;
        }

        ArcadeGui.Holder open(Machine machine, Player player) {
            queue.clear();
            service.open(player, machine);
            try {
                while (!queue.isEmpty()) queue.remove().run();
                throw new AssertionError("No lobby rendered: " + machine.name + " / " + messages);
            } catch (Captured menu) {
                return menu.holder;
            }
        }

        void click(Player actor, ArcadeGui.Holder holder, String action) throws Exception {
            for (int slot = 0; slot < 27; slot++) {
                var button = holder.button(slot);
                if (button != null && action.equals(button.action())) {
                    var handle = ArcadeService.class.getDeclaredMethod("action", UUID.class, ArcadeService.View.class, ArcadeGui.Button.class);
                    handle.setAccessible(true);
                    handle.invoke(service, actor.getUniqueId(), holder.view(), button);
                    return;
                }
            }
            throw new AssertionError("Missing button: " + action);
        }
    }

    private static void rankings(Path dir) throws Exception {
        var f = new Fixture(dir);
        var ranking = f.plugin.rank();
        var machine = f.machine(Machine.Kind.MEMORY);
        var other = f.machine(Machine.Kind.WHEEL);
        var actor = f.player(1);
        check(new ArcadeGui.Button("rank", 0).equals(f.open(machine, actor).button(7)), "Empty lobby ranking missing");
        f.plugin.cfg().rankEnabled = false;
        check(f.open(machine, actor).button(7) == null, "Disabled ranking exposed");
        f.plugin.cfg().rankEnabled = true;
        var scores = new HashMap<UUID, Long>();
        var names = new HashMap<UUID, String>();
        var random = new Random(20261212);
        for (int turn = 0; turn < 2000; turn++) {
            int index = random.nextInt(100);
            UUID id = new UUID(0, index);
            String name = "P" + (index % 7);
            long bet = random.nextInt(5) + 1;
            names.put(id, name);
            scores.merge(id, bet, Long::sum);
            ranking.add(machine, id, name, bet);
            int count = random.nextInt(24);
            var expected = scores.keySet().stream().sorted(java.util.Comparator
                .<UUID>comparingLong(scores::get).reversed().thenComparing(names::get, String.CASE_INSENSITIVE_ORDER)
                .thenComparing(UUID::toString)).limit(Math.min(count, 20)).toList();
            var actual = ranking.top(machine, count);
            check(actual.size() == expected.size(), "Ranking length");
            for (int i = 0; i < actual.size(); i++) {
                var row = actual.get(i);
                check(row.id.equals(expected.get(i)) && row.in == scores.get(row.id) && row.rank == i + 1, "Stale ranking at turn " + turn);
            }
        }
        var previous = ranking.top(machine, 20);
        var first = previous.getFirst();
        ranking.add(other, first.id, "Renamed", 1);
        check(ranking.top(machine, 20).stream().anyMatch(row -> row.id.equals(first.id) && row.name.equals("Renamed")), "Rename on another machine");
        check(!previous.getFirst().name.equals("Renamed"), "Changed published snapshot");
        var slot = com.minevegascasino.plugin.data.RankGui.class.getDeclaredMethod("rowSlot", int.class);
        slot.setAccessible(true);
        var occupied = new java.util.HashSet<>(List.of(4, com.minevegascasino.plugin.data.RankGui.BACK_SLOT,
            com.minevegascasino.plugin.data.RankGui.CLOSE_SLOT));
        for (int i = 0; i < 20; i++) {
            int pos = (int) slot.invoke(null, i);
            check(pos >= 0 && pos < 54 && occupied.add(pos), "Overlapping rank slot " + pos);
        }
    }

    private static void lobby(Path dir) throws Exception {
        var f = new Fixture(dir);
        for (Machine.Kind kind : List.of(Machine.Kind.PRESSDICE, Machine.Kind.MEMORY, Machine.Kind.VOYAGE)) {
            Machine machine = f.machine(kind);
            var seats = new java.util.LinkedHashMap<UUID, Boolean>();
            var random = new Random(0xC3E2ED1L);
            for (int step = 0; step < 100; step++) {
                Player actor = f.player(random.nextInt(4));
                UUID id = actor.getUniqueId();
                var before = f.open(machine, actor);
                String action = !seats.containsKey(id) ? "join" : random.nextBoolean() ? "ready" : "leave";
                f.click(actor, before, action);
                if (action.equals("leave")) seats.remove(id);
                else seats.put(id, action.equals("ready") && !seats.get(id));
                var view = f.open(machine, actor).view();
                String at = kind + " step=" + step + " action=" + action;
                check(view.version() == before.view().version() + 1, "version " + at);
                check(view.seats().stream().map(seat -> seat.id()).toList().equals(List.copyOf(seats.keySet())), "seats " + at);
                check(java.util.Objects.equals(view.host(), seats.isEmpty() ? null : seats.firstEntry().getKey()), "host " + at);
                check(view.ready().equals(seats.keySet().stream().filter(seats::get).collect(java.util.stream.Collectors.toSet())), "ready " + at);
                if (action.equals("ready")) {
                    f.click(actor, before, action);
                    var stale = f.open(machine, actor).view();
                    check(stale.version() == view.version() && stale.ready().equals(view.ready()), "stale ready " + at);
                }
            }
        }
    }

    private static void poker(Path dir) throws Exception {
        for (int seconds : new int[]{-1, 15, 37, 300, 301}) {
            var f = new Fixture(dir);
            var yaml = new YamlConfiguration();
            yaml.set("poker.turn-seconds", seconds);
            f.plugin.cfg().load(yaml, f.plugin.getLogger());
            int expected = Math.max(15, Math.min(seconds, 300));
            check(f.plugin.cfg().pokerTurnSeconds == expected, "configured poker limit: " + seconds);
            var machine = f.machine(Machine.Kind.POKER);
            var solo = new PokerTask(f.plugin, machine, f.player(3), 10, 42L);
            solo.begin();
            for (int i = 0; i < 100 && !solo.canCall(); i++) solo.run();
            check(solo.canFold() && solo.secondsLeft() == expected, "solo deadline: " + seconds);
            for (int i = 0; i < expected * 20 - 1; i++) solo.run();
            check(solo.canCall(), "premature solo timeout: " + seconds);
            solo.run(); solo.run();
            check(!solo.canCall() && !solo.canFold() && solo.result() == PokerTable.FOLD && machine.totals().moneyIn() == 10,
                "solo timeout must fold at ante only: " + seconds);
            solo.call(); solo.fold();
            check(machine.totals().spins() == 1 && !solo.called(), "action replay after timeout");

            var constructor = PokerRound.class.getDeclaredConstructor(MineVegasCasinoPlugin.class, Machine.class,
                int.class, List.class, long.class);
            constructor.setAccessible(true);
            var seats = List.of(new PokerRound.Sit(f.player(2), 2), new PokerRound.Sit(f.player(0), 0), new PokerRound.Sit(f.player(1), 1));
            var round = constructor.newInstance(f.plugin, f.machine(Machine.Kind.POKER), 10, seats, 42L);
            invoke(round, "begin");
            UUID a = f.player(0).getUniqueId(), b = f.player(1).getUniqueId(), c = f.player(2).getUniqueId();
            for (int i = 0; i < 100 && !round.canAct(a); i++) round.run();
            check(round.canAct(a) && round.boardCount() == 3 && round.seatOf(c).index() == 2, "seat order or flop");
            round.fold(c);
            check(!round.seatOf(c).folded(), "out-of-turn fold");
            round.call(a); round.call(b); round.call(c);
            check(round.boardCount() == 4 && !round.canAct(a), "checks did not advance to turn card");
            for (int i = 0; i < 100 && !round.canAct(a); i++) round.run();
            check(round.canAct(a), "new street failed to reopen betting");
            for (int i = 0; i < expected * 20 - 1; i++) round.run();
            check(round.canAct(a), "premature multiplayer timeout: " + seconds);
            round.run(); round.run();
            check(round.seatOf(a).folded() && round.canAct(b) && !round.seatOf(b).folded(), "timeout handoff: " + seconds);
            round.call(b); round.call(c);
            check(round.boardCount() == 5, "folded seat blocked river");
        }
    }

    private static void languageAndActions(Path dir) throws Exception {
        var bundled = Lang.class.getDeclaredMethod("bundled", String.class);
        bundled.setAccessible(true);
        for (String language : List.of("zh_CN", "en")) {
            field(Lang.class, "active").set(null, bundled.invoke(null, language));
            String[] help = Msg.plain(Lang.text("admin.rename.help")).trim().split("\\s+");
            check(help.length >= 5 && help[0].equals("/slot") && SlotCommands.resolve(new String[]{help[1], help[2]}) == SlotCommands.Action.RENAME,
                "rename help route: " + language);
            String updated = Msg.plain(Lang.text("admin.factors.updated", "{1}", "TestTable", "2.25"));
            check(updated.contains("{1}") && updated.contains("TestTable") && updated.contains("2.25"), "factor placeholders: " + language);
            for (int count : new int[]{10, 11}) {
                var f = new Fixture(dir);
                var task = new BlackjackTask(f.plugin, f.machine(Machine.Kind.BLACKJACK), f.player(0), 10, 42L);
                f.plugin.track(task);
                set(task, "phase", 1);
                set(task, "pn", count);
                task.hit(); task.hit();
                int phase = field(BlackjackTask.class, "phase").getInt(task);
                check(task.playerCount() == 11 && !task.canDouble(), "blackjack card limit: " + count);
                String prompt = Msg.plain(Lang.text("game.blackjack.auto-stand", 11));
                check(count == 10 ? phase == 2 && f.messages.isEmpty()
                    : phase == 3 && prompt.contains("11") && f.messages.equals(List.of(prompt)), "auto stand: " + language + "/" + count);
            }
        }
        for (int mask = 0; mask < 16; mask++) {
            boolean admin = (mask & 4) != 0;
            var access = new SlotCommands.Access((mask & 1) != 0, (mask & 2) != 0, admin, (mask & 8) != 0);
            for (String alias : List.of("rename", "RENAME", "改名", "重命名")) {
                String[] args = {"admin", alias, "Ta"};
                var route = SlotCommands.resolve(args);
                check(route == SlotCommands.Action.RENAME && SlotCommands.allowed(route, access) == admin, "rename permissions: " + mask);
                var names = SlotCommands.complete(args, access, List::of, List::of, () -> {
                    if (!admin) throw new AssertionError("unauthorized machine lookup");
                    return List.of("Table1", "Other", "Table1");
                });
                check(names.equals(admin ? List.of("Table1") : List.of()), "rename completion: " + mask);
            }
        }
    }

    private static void presentation(Path dir) throws Exception {
        Fixture f = new Fixture(dir);
        var titles = new ArrayList<net.kyori.adventure.title.Title>();
        World away = proxy(World.class, (p, method, args) -> { throw new AssertionError(method); });
        Location eye = new Location(f.world, .5, 65, .5);
        Player player = proxy(Player.class, (p, method, args) -> switch (method.getName()) {
            case "showTitle" -> { titles.add((net.kyori.adventure.title.Title) args[0]); yield null; }
            case "getWorld" -> eye.getWorld();
            case "getX" -> eye.getX();
            case "getZ" -> eye.getZ();
            case "getEyeLocation" -> eye;
            default -> throw new AssertionError(method);
        });
        UUID viewer = new UUID(7, 8);
        for (Machine.Kind kind : Machine.Kind.values()) {
            Machine m = f.machine(kind);
            Location centre = f.plugin.machines().hitCentre(m);
            eye.setWorld(f.world);
            eye.setX(centre.getX()); eye.setY(centre.getY()); eye.setZ(centre.getZ());
            check(!f.plugin.machines().tooFarToUse(player, m), "centre rejected: " + kind);
            eye.setWorld(away);
            check(f.plugin.machines().tooFarToUse(player, m), "world mismatch accepted: " + kind);
            eye.setWorld(f.world); eye.add(4 + m.hitWidth(), 0, 0);
            check(f.plugin.machines().tooFarToUse(player, m), "distant interaction: " + kind);
            for (int quarters = 0; quarters <= 400; quarters++) {
                m.playerFactor(viewer, quarters / 4.0);
                String expected = Long.toString((101L * quarters + 2) / 4);
                check(com.minevegascasino.plugin.machine.Payouts.preview(101, m, viewer).equals(expected), "personal preview " + kind);
                check(com.minevegascasino.plugin.machine.Payouts.preview(101, m, new UUID(7, 9)).equals("101"), "factor leakage " + kind);
            }
            com.minevegascasino.plugin.games.shared.GameResults.showTitle(f.plugin, player, kind.key(), "test");
            check(titles.size() == kind.ordinal() + 1 && titles.getLast().times().stay().equals(java.time.Duration.ofSeconds(3)),
                "result title timing " + kind);
        }
        for (long due : new long[]{0, 50, 100, 150}) {
            com.minevegascasino.plugin.games.shared.GameResults.showSettlement(f.plugin, player, 100, due, false);
            var shown = titles.getLast();
            String title = Msg.plain(Msg.legacy(shown.title()));
            check(title.contains(due < 100 ? "-" + (100 - due) : due > 100 ? "+50" : "±0"), "Net amount: " + title);
            check(Msg.plain(Msg.legacy(shown.subtitle())).contains(Long.toString(due)), "Returned amount");
        }
        com.minevegascasino.plugin.games.shared.GameResults.showSettlement(f.plugin, player, 100, 500, true);
        check(Msg.plain(Msg.legacy(titles.getLast().title())).equals(Msg.plain(Lang.text("game.common.net-pending"))), "Failed deposit announced as a win");
    }

    private static void hitboxRecovery(Path dir) throws Exception {
        Fixture fixture = new Fixture(dir);
        MachineManager manager = fixture.plugin.machines();
        set(manager, "byEntity", new ConcurrentHashMap<>());
        var spawns = new java.util.concurrent.atomic.AtomicLong();
        set(manager, "spawnedTotal", spawns);
        var hits = new HashMap<UUID, org.bukkit.entity.Interaction>();
        var loaded = new java.util.concurrent.atomic.AtomicBoolean(true);
        World world = proxy(World.class, (p, method, args) -> switch (method.getName()) {
            case "getName" -> "history";
            case "isChunkLoaded" -> loaded.get();
            case "spawn" -> {
                check(args[1] == org.bukkit.entity.Interaction.class, "Repair replaced visual entities");
                UUID id = UUID.randomUUID();
                float[] dimensions = new float[2];
                var hit = proxy(org.bukkit.entity.Interaction.class, (entity, call, values) -> switch (call.getName()) {
                    case "getUniqueId" -> id;
                    case "isValid", "isResponsive", "addScoreboardTag" -> true;
                    case "getInteractionWidth" -> dimensions[0];
                    case "getInteractionHeight" -> dimensions[1];
                    case "setInteractionWidth" -> { dimensions[0] = (float) values[0]; yield null; }
                    case "setInteractionHeight" -> { dimensions[1] = (float) values[0]; yield null; }
                    case "setResponsive", "setPersistent", "setInvulnerable", "setGravity" -> null;
                    default -> throw new AssertionError(call);
                });
                @SuppressWarnings("unchecked") var init = (java.util.function.Consumer<org.bukkit.entity.Interaction>) args[2];
                init.accept(hit);
                hits.put(id, hit);
                yield hit;
            }
            default -> throw new AssertionError(method);
        });
        Server server = proxy(Server.class, (p, method, args) -> switch (method.getName()) {
            case "getWorld" -> world;
            case "getEntity" -> hits.get(args[0]);
            default -> throw new AssertionError(method);
        });
        field(Bukkit.class, "server").set(null, server);
        for (Machine.Kind kind : Machine.Kind.values()) {
            Machine machine = fixture.machine(kind);
            machine.busy = true;
            UUID part = UUID.randomUUID();
            machine.parts.add(part);
            long before = spawns.get();
            manager.checkHitboxes();
            var first = hits.remove(machine.hitId);
            check(first != null && manager.machineOf(first) == machine, "Hitbox not indexed: " + kind);
            loaded.set(false);
            manager.checkHitboxes();
            check(spawns.get() == before + 1, "Repair forced unloaded chunk");
            loaded.set(true);
            manager.checkHitboxes();
            manager.checkHitboxes();
            var current = hits.get(machine.hitId);
            check(current != null && manager.machineOf(first) == null && manager.machineOf(current) == machine, "Stale entity mapping: " + kind);
            check(current.getInteractionWidth() == machine.hitWidth() && current.getInteractionHeight() == machine.hitHeight(), "Hitbox size: " + kind);
            check(spawns.get() == before + 2 && machine.busy && machine.parts.equals(List.of(part)), "Duplicate hit or state reset: " + kind);
            machine.retire();
            hits.remove(machine.hitId);
            manager.checkHitboxes();
            check(spawns.get() == before + 2, "Retired machine respawned");
        }
    }

    private static void sicbo(Path dir) throws Exception {
        var first = new Fixture(dir);
        for (int i = 0; i < 3; i++) first.plugin.setSicboPick(first.player(i), i);
        check(first.saves.size() == 1, "Sic Bo choices should share a pending save");
        first.saves.remove().run();
        var f = new Fixture(dir);
        invoke(f.plugin, "loadBets");
        for (int i = 0; i < 3; i++) {
            Player p = f.player(i);
            check(f.plugin.hasSicboPick(p) && f.plugin.sicboPickOf(p) == i, "players.yml round trip " + i);
            f.plugin.setSicboPick(p, i);
        }
        check(f.saves.isEmpty() && !f.plugin.hasSicboPick(f.player(3)), "Absent vs explicit small, or duplicate save");
        Machine machine = f.machine(Machine.Kind.SICBO);
        var menu = f.open(machine, f.player(2));
        check(menu.view().selection() == 2, "Sic Bo: persisted triple reopened as " + menu.view().selection());
        var newcomer = f.open(machine, f.player(3));
        check(newcomer.view().selection() == -1, "No default pick for an unregistered player");
        check(f.open(machine, f.player(0)).view().selection() == 0, "Explicit small treated as absent");
        check(f.open(machine, f.player(1)).view().selection() == 1, "Same table lost big selection");
        f.click(f.player(3), newcomer, "solo");
        check(!machine.busy && !f.plugin.isSpinning(f.player(3)), "Sic Bo: newcomer inherited another player's choice");
        f.queue.remove().run();
        check(f.messages.contains(Msg.plain(Lang.text("game.arcade.sicbo-pick"))), "Sic Bo: missing explicit pick reminder");
        f.click(f.player(3), newcomer, "select");
        check(f.plugin.hasSicboPick(f.player(3)) && f.open(machine, f.player(3)).view().selection() == 0,
            "Explicit small did not persist for newcomer");
        menu = f.open(machine, f.player(2));
        check(menu.view().selection() == 2, "Another player's choice replaced triple");
        f.click(f.player(2), menu, "solo");
        check(machine.busy && f.plugin.isSpinning(f.player(2)), "Selected player could not start");
        var snapshot = f.open(machine, f.player(2)).view().round().snapshot();
        check(Long.valueOf(2).equals(snapshot.numbers().get("selection")), "Wrong Sic Bo option passed to game");
    }

    private static <T> T allocate(Class<T> type) throws Exception {
        Class<?> unsafe = Class.forName("sun.misc.Unsafe");
        return type.cast(unsafe.getMethod("allocateInstance", Class.class).invoke(field(unsafe, "theUnsafe").get(null), type));
    }

    private static void set(Object target, String name, Object value) throws Exception {
        field(target.getClass(), name).set(target, value);
    }

    private static Object invoke(Object target, String name) throws Exception {
        var method = target.getClass().getDeclaredMethod(name);
        method.setAccessible(true);
        return method.invoke(target);
    }

    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler));
    }

    private static Field field(Class<?> type, String name) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks++;
    }
}
