package com.minevegascasino.plugin.shop;

import com.minevegascasino.plugin.MineVegasCasinoPlugin;
import com.minevegascasino.plugin.i18n.Msg;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import org.bukkit.Material;
import org.bukkit.Server;
import org.bukkit.configuration.serialization.ConfigurationSerialization;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitScheduler;

/** Offline checks: real shop/route/serialization code with bounded inventory and ItemStack doubles. */
public final class ShopChecks {
    private static int checks;

    public static void main(String[] args) throws Exception {
        check(PointsGui.Delivery.afterRejectedCommand(false, 0) == PointsGui.Delivery.FAILED, "no delivery started");
        check(PointsGui.Delivery.afterRejectedCommand(true, 0) == PointsGui.Delivery.PARTIAL_FAILURE, "item delivery prevents full refund");
        check(PointsGui.Delivery.afterRejectedCommand(false, 1) == PointsGui.Delivery.PARTIAL_FAILURE, "prior dispatch prevents full refund");
        slotMigration();
        persistenceAndCopy();
        routeMatrix();
        eventBoundaries();
        concurrentEditorTransactions();
        System.out.println("ShopChecks: " + checks + " checks passed (offline doubles; live client drag and CraftItemStack components not claimed)");
    }

    private static Shop.Item product(String id, int slot) {
        Shop.Item item = new Shop.Item(id, 100, Material.PAPER, 1, id, List.of(), null, 0, new ArrayList<>(List.of("say {player}")), null);
        item.slot = slot;
        return item;
    }

    private static void slotMigration() throws Exception {
        Set<Integer> legal = Set.of(10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34);
        check(PointsGui.ITEM_SLOTS.length == legal.size(), "exactly 21 product cells");
        for (int slot = -2; slot <= 90; slot++) check(Shop.legalSlot(slot) == legal.contains(slot), "legal raw slot " + slot);
        Shop shop = new Shop();
        Shop.Item legacy = product("legacy", -1);
        Shop.Item explicit = product("explicit", 10);
        Shop.Item duplicate = product("duplicate", 10);
        Shop.Item invalid = product("invalid", 49);
        shop.items().addAll(List.of(legacy, explicit, duplicate, invalid));
        shop.assignSlots();
        check(explicit.slot == 10 && legacy.slot == 11, "explicit slot is reserved before legacy migration");
        check(duplicate.slot == 12 && invalid.slot == 13 && shop.warnings().size() == 2, "duplicates and invalid slots recover deterministically without overwrite");
        shop.assignSlots();
        check(shop.warnings().size() == 2 && duplicate.slot == 12, "migration is idempotent");
        shop.remove(0);
        check(shop.atSlot(11) == null && duplicate.slot == 12, "deletion leaves a hole");
        shop.move(shop.items().indexOf(duplicate), -1);
        check(duplicate.slot == 11 && shop.atSlot(12) == null, "move into a hole changes only physical position");
        shop.move(shop.items().indexOf(duplicate), -1);
        check(duplicate.slot == 10 && explicit.slot == 11, "move swaps occupied physical positions");
        shop.move(shop.items().indexOf(duplicate), -1);
        check(duplicate.slot == 10, "cannot move past first product cell");
        Shop overflow = new Shop();
        for (int index = 0; index < 23; index++) overflow.items().add(product("overflow" + index, -1));
        overflow.assignSlots();
        check(overflow.items().stream().filter(item -> Shop.legalSlot(item.slot)).count() == 21 && overflow.items().size() == 23, "overflow is retained without overwriting visible goods");

        Path directory = Files.createTempDirectory("casino-shop-migration-");
        try {
            Path file = directory.resolve("shop.yml");
            Files.writeString(file, "items:\n  old_a:\n    cost: 10\n    icon: PAPER\n    commands: [say a]\n  old_b:\n    cost: 20\n    icon: PAPER\n    commands: [say b]\n  fixed:\n    slot: 34\n    cost: 30\n    icon: PAPER\n    commands: [say c]\n  bad_type:\n    slot: '10'\n    cost: 40\n    icon: PAPER\n    commands: [say d]\n  bad_reserved:\n    slot: 49\n    cost: 50\n    icon: PAPER\n    commands: [say e]\n  duplicate:\n    slot: 34\n    cost: 60\n    icon: PAPER\n    commands: [say f]\n");
            Shop loaded = new Shop();
            loaded.loadFile(file.toFile(), Logger.getAnonymousLogger());
            check(loaded.byId("old_a").slot == 10 && loaded.byId("old_b").slot == 11, "old files retain original order");
            check(loaded.byId("fixed").slot == 34 && loaded.byId("duplicate").slot == 14, "valid and duplicate configured slots migrate deterministically");
            check(loaded.byId("bad_type").slot == 12 && loaded.byId("bad_reserved").slot == 13 && loaded.warnings().size() == 3, "wrong type and reserved slots are warned and recovered");
            check(loaded.save(file.toFile()), "migrated shop saves");
            Shop reloaded = new Shop();
            reloaded.loadFile(file.toFile(), Logger.getAnonymousLogger());
            check(reloaded.warnings().isEmpty() && reloaded.byId("old_b").slot == 11 && reloaded.byId("fixed").slot == 34, "saved migration reloads cleanly");
        } finally { deleteTree(directory); }
    }

    private static void persistenceAndCopy() throws Exception {
        ConfigurationSerialization.registerClass(Template.class, "CasinoShopTestTemplate");
        Path directory = Files.createTempDirectory("casino-shop-copy-");
        try {
            Template source = new Template(37);
            source.meta.name = Component.text("Lucky ", NamedTextColor.GOLD).append(Component.translatable("item.minecraft.diamond"));
            source.meta.lore = new ArrayList<>(List.of(Component.text("Rich lore", NamedTextColor.GREEN), Component.translatable("item.minecraft.paper")));
            source.meta.extras.putAll(Map.of("pdc:casino:serial", "unique-37", "enchantment:mending", "1", "item_model", "minevegascasino:test/chip", "custom_model_data", "9001", "max_stack_size", "99"));
            Template original = source.clone();
            Shop shop = new Shop();
            Shop.Item item = shop.addStack(source, 100, 31);
            check(item.slot == 31 && shop.atSlot(10) == null, "template lands at requested empty cell, not append position");
            check(item.stack != source && source.equals(original) && item.reward().equals(original), "template copy never consumes or aliases source");
            source.setAmount(99);
            Shop.Item large = shop.addStack(source, 200, 34);
            check(large.amount() == 99, "copy preserves component-defined quantities until explicitly edited");
            source.setAmount(37);
            large.slot = 33;
            check(item.amount() == 37, "later cursor changes do not change template");
            ItemStack view = Shop.view(item.stack, "", List.of("&eCost: 100", "&aClick"));
            check(source.equals(original) && item.stack.equals(original), "preview lore never mutates source or reward");
            check(((Template) view).meta.lore.size() == original.meta.lore.size() + 3, "preview appends separated instructions to rich lore");
            check(((Template) view).meta.name.equals(original.meta.name) && ((Template) view).meta.extras.equals(original.meta.extras), "preview preserves component name, PDC, enchantment and model fixture data");
            PointsGui.Offer offer = PointsGui.Offer.snapshot(item);
            item.slot = 32;
            check(!offer.matchesCurrent(), "moving product invalidates stale purchase snapshot");
            item.slot = 31;
            check(offer.matchesCurrent(), "unchanged stable offer matches");
            item.commands.add("say changed");
            check(!offer.matchesCurrent(), "command change invalidates purchase snapshot");
            item.commands.clear();
            Shop.State before = shop.snapshot();
            item.setAmount(1);
            item.setLore(List.of("edited"));
            item.cost = 999;
            shop.remove(1);
            shop.restore(before);
            check(shop.items().getFirst() == item && item.amount() == 37 && item.cost == 100 && item.lore.isEmpty() && shop.items().size() == 2, "rollback restores fields, component clone and original item identities");
            Path file = directory.resolve("shop.yml");
            check(shop.save(file.toFile()), "exact template and positions save atomically");
            check(!Files.exists(directory.resolve("shop.yml.tmp")), "successful atomic save leaves no temporary file");
            Shop reloaded = new Shop();
            reloaded.loadFile(file.toFile(), Logger.getAnonymousLogger());
            check(reloaded.byId(item.id) != null, "serialized template can be reloaded: " + reloaded.warnings() + "; " + Files.readString(file));
            check(reloaded.byId(item.id).slot == 31 && reloaded.atSlot(10) == null && reloaded.atSlot(33) != null, "chosen positions and holes survive reload");
            check(reloaded.byId(item.id).reward().equals(original), "serialized fixture roundtrip retains rich name/lore and PDC/enchantment/model fields");
            Path blocked = directory.resolve("blocked");
            Files.writeString(blocked, "not a directory");
            check(!shop.save(blocked.resolve("shop.yml").toFile()) && source.equals(original), "save failure reports false and leaves real source unchanged");

            Fixture fixture = new Fixture(shop);
            setField(JavaPlugin.class, fixture.plugin, "dataFolder", blocked.toFile());
            before = shop.snapshot();
            item.cost = 987;
            Method notify = ShopEdit.class.getDeclaredMethod("notifySave", MineVegasCasinoPlugin.class, Player.class, Shop.class, Shop.State.class, String.class);
            notify.setAccessible(true);
            boolean saved = (boolean) notify.invoke(null, fixture.plugin, fixture.player, shop, before, "SUCCESS_SENTINEL");
            check(!saved && item.cost == 100 && source.equals(original), "failed editor save rolls back mutation without consuming source");
            check(fixture.messages.stream().noneMatch(message -> message.contains("SUCCESS_SENTINEL")), "failed save never sends success message");
        } finally {
            ConfigurationSerialization.unregisterClass(Template.class);
            deleteTree(directory);
        }
    }

    private static void routeMatrix() {
        Set<InventoryAction> ordinary = Set.of(InventoryAction.NOTHING, InventoryAction.PICKUP_ALL, InventoryAction.PICKUP_HALF,
            InventoryAction.PICKUP_ONE, InventoryAction.PICKUP_SOME, InventoryAction.PLACE_ALL, InventoryAction.PLACE_ONE,
            InventoryAction.PLACE_SOME, InventoryAction.SWAP_WITH_CURSOR);
        for (ClickType click : ClickType.values()) {
            for (InventoryAction action : InventoryAction.values()) {
                boolean expected = (click == ClickType.LEFT || click == ClickType.RIGHT) && ordinary.contains(action);
                check(ShopEdit.ordinaryClick(click, action, false) == expected, "click route " + click + "/" + action);
                check(!ShopEdit.ordinaryClick(click, action, true), "creative route denied " + click + "/" + action);
            }
        }
        check(ShopEdit.dragRoute(Set.of(10, 11, 34), 54, true) == ShopEdit.DragRoute.TEMPLATE, "all legal template cells accept drag");
        check(ShopEdit.dragRoute(Set.of(54, 55, 89), 54, true) == ShopEdit.DragRoute.BOTTOM, "bottom inventory drag sorts normally");
        check(ShopEdit.dragRoute(Set.of(10, 54), 54, true) == ShopEdit.DragRoute.DENY, "mixed top-bottom drag is rejected atomically");
        check(ShopEdit.dragRoute(Set.of(10, 4), 54, true) == ShopEdit.DragRoute.DENY, "mixed product-reserved drag is rejected");
        check(ShopEdit.dragRoute(Set.of(10), 54, false) == ShopEdit.DragRoute.DENY, "item editor icons never accept vanilla drag");
        check(ShopEdit.dragRoute(Set.of(), 54, true) == ShopEdit.DragRoute.DENY, "empty drag fails closed");
        check(ShopEdit.dragRoute(Set.of(-1, 10), 54, true) == ShopEdit.DragRoute.DENY, "outside slot fails closed");
        check(ShopEdit.dragRoute(Set.of(90), 54, true) == ShopEdit.DragRoute.DENY, "unknown slot fails closed");
    }

    private static void eventBoundaries() throws Exception {
        Fixture fixture = new Fixture(new Shop());
        InventoryClickEvent bottom = fixture.click(66, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        ShopEdit.clickList(fixture.plugin, fixture.player, bottom, fixture.top, fixture.holder);
        check(!bottom.isCancelled() && fixture.tasks.isEmpty(), "real bottom pickup remains vanilla and queues no GUI action");
        fixture.cursor = new Template(7);
        InventoryClickEvent template = fixture.click(31, ClickType.LEFT, InventoryAction.PLACE_ALL);
        check(ShopEdit.source(fixture.player, template) != fixture.cursor, "cursor template is cloned from arbitrary inventory pickup");
        ShopEdit.clickList(fixture.plugin, fixture.player, template, fixture.top, fixture.holder);
        ShopEdit.clickList(fixture.plugin, fixture.player, fixture.click(31, ClickType.LEFT, InventoryAction.PLACE_ALL), fixture.top, fixture.holder);
        check(template.isCancelled() && fixture.tasks.size() == 1 && fixture.cursor.getAmount() == 7, "rapid duplicate top clicks cancel movement and queue only one mutation");
        ShopEdit.close(fixture.player, fixture.top);
        fixture.flush();
        check(fixture.shop.empty() && fixture.cursor.getAmount() == 7, "close before deferred click never lists or returns extra template");
        fixture = new Fixture(new Shop());
        fixture.cursor = new Template(4);
        InventoryDragEvent drag = fixture.drag(Set.of(10, 31));
        ShopEdit.drag(fixture.plugin, fixture.player, drag, fixture.top);
        check(drag.isCancelled() && fixture.tasks.size() == 1 && fixture.cursor.getAmount() == 4, "legal drag cancels vanilla movement and defers template copy");
        ShopEdit.invalidate(fixture.id);
        fixture.flush();
        check(fixture.shop.empty() && fixture.cursor.getAmount() == 4, "quit invalidation prevents delayed drag mutation or extra cursor return");
        fixture = new Fixture(new Shop());
        InventoryDragEvent mixed = fixture.drag(Set.of(10, 54));
        ShopEdit.drag(fixture.plugin, fixture.player, mixed, fixture.top);
        check(mixed.isCancelled() && fixture.tasks.isEmpty(), "actual mixed drag never writes or moves real items");
        InventoryDragEvent bottomDrag = fixture.drag(Set.of(54, 89));
        ShopEdit.drag(fixture.plugin, fixture.player, bottomDrag, fixture.top);
        check(!bottomDrag.isCancelled() && fixture.tasks.isEmpty(), "actual bottom-only drag remains usable");
        InventoryClickEvent prevented = fixture.click(55, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        prevented.setCancelled(true);
        ShopEdit.clickList(fixture.plugin, fixture.player, prevented, fixture.top, fixture.holder);
        check(prevented.isCancelled(), "another plugin's cancellation is never undone");
        fixture.allowed = false;
        InventoryClickEvent denied = fixture.click(55, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        ShopEdit.clickList(fixture.plugin, fixture.player, denied, fixture.top, fixture.holder);
        check(denied.isCancelled() && fixture.tasks.isEmpty(), "revoked permission blocks bottom movement and top actions");
        fixture.allowed = true;
        fixture.cursor = null;
        check(ShopEdit.source(fixture.player, fixture.click(10, ClickType.LEFT, InventoryAction.NOTHING)) == null, "empty cursor does not fall back to main hand");
        ShopEdit.clickList(fixture.plugin, fixture.player, fixture.click(49, ClickType.LEFT, InventoryAction.PICKUP_ALL), fixture.top, fixture.holder);
        fixture.allowed = false;
        fixture.flush();
        check(fixture.closes == 0, "permission is checked again before deferred action");
        fixture.allowed = true;
        ShopEdit.clickList(fixture.plugin, fixture.player, fixture.click(49, ClickType.LEFT, InventoryAction.PICKUP_ALL), fixture.top, fixture.holder);
        setField(MineVegasCasinoPlugin.class, fixture.plugin, "shop", new Shop());
        fixture.flush();
        check(fixture.closes == 0, "reload identity guard invalidates queued old-shop action");
        setField(MineVegasCasinoPlugin.class, fixture.plugin, "shop", fixture.shop);
        ShopEdit.clickList(fixture.plugin, fixture.player, fixture.click(49, ClickType.LEFT, InventoryAction.PICKUP_ALL), fixture.top, fixture.holder);
        ShopEdit.invalidateAll();
        fixture.flush();
        check(fixture.closes == 0, "disable/reload invalidation prevents stale deferred action");
        fixture = new Fixture(new Shop());
        ShopEdit.ListHolder old = fixture.holder;
        ShopEdit.ListHolder newer = new ShopEdit.ListHolder(fixture.id, fixture.shop);
        ShopEdit.close(fixture.player, fixture.top);
        check(!old.activeView() && newer.activeView(), "closing replaced view cannot invalidate the new holder");
        ShopEdit.invalidateAll();
        fixture = new Fixture(new Shop());
        for (ClickType dangerous : List.of(ClickType.SHIFT_LEFT, ClickType.SHIFT_RIGHT, ClickType.NUMBER_KEY,
            ClickType.DOUBLE_CLICK, ClickType.DROP, ClickType.CONTROL_DROP, ClickType.SWAP_OFFHAND, ClickType.MIDDLE, ClickType.CREATIVE)) {
            InventoryClickEvent event = fixture.click(55, dangerous, InventoryAction.UNKNOWN);
            ShopEdit.clickList(fixture.plugin, fixture.player, event, fixture.top, fixture.holder);
            check(event.isCancelled() && fixture.tasks.isEmpty(), "actual dangerous click is cancelled: " + dangerous);
        }
        ShopEdit.clickList(fixture.plugin, fixture.player, fixture.click(49, ClickType.LEFT, InventoryAction.PICKUP_ALL), fixture.top, fixture.holder);
        fixture.flush();
        check(fixture.closes == 1, "ordinary close button runs once after event routing");
        ShopEdit.invalidateAll();
    }

    private static void concurrentEditorTransactions() throws Exception {
        Shop shared = new Shop();
        Fixture first = new Fixture(shared);
        Fixture second = new Fixture(shared);
        Path directory = Files.createTempDirectory("casino-shop-concurrent-");
        try {
            Path blocked = directory.resolve("blocked");
            Files.writeString(blocked, "not a directory");
            setField(JavaPlugin.class, first.plugin, "dataFolder", directory.toFile());
            setField(JavaPlugin.class, second.plugin, "dataFolder", blocked.toFile());
            Method defer = java.util.Arrays.stream(ShopEdit.class.getDeclaredMethods()).filter(method -> method.getName().equals("defer")).findFirst().orElseThrow();
            defer.setAccessible(true);
            java.util.concurrent.CountDownLatch entered = new java.util.concurrent.CountDownLatch(1);
            java.util.concurrent.CountDownLatch secondStarted = new java.util.concurrent.CountDownLatch(1);
            java.util.concurrent.atomic.AtomicBoolean bothLocked = new java.util.concurrent.atomic.AtomicBoolean(true);
            java.util.concurrent.ConcurrentLinkedQueue<Throwable> failures = new java.util.concurrent.ConcurrentLinkedQueue<>();
            Runnable firstEdit = () -> {
                try {
                    bothLocked.compareAndSet(true, Thread.holdsLock(shared));
                    entered.countDown();
                    if (!secondStarted.await(5, java.util.concurrent.TimeUnit.SECONDS)) throw new AssertionError("second administrator did not start");
                    Shop.State before = shared.snapshot();
                    shared.items().add(product("committed", 10));
                    if (!persist(first, before)) throw new AssertionError("first administrator must save successfully");
                } catch (Throwable failure) { failures.add(failure); }
            };
            Runnable secondEdit = () -> {
                try {
                    bothLocked.compareAndSet(true, Thread.holdsLock(shared));
                    Shop.State before = shared.snapshot();
                    shared.items().add(product("rolled_back", 11));
                    if (persist(second, before)) throw new AssertionError("second administrator's save must fail");
                } catch (Throwable failure) { failures.add(failure); }
            };
            defer.invoke(null, first.plugin, first.player, first.holder, firstEdit);
            defer.invoke(null, second.plugin, second.player, second.holder, secondEdit);
            Thread firstThread = new Thread(first.tasks.remove(), "shop-check-first");
            Thread secondThread = new Thread(() -> { secondStarted.countDown(); second.tasks.remove().run(); }, "shop-check-second");
            firstThread.start();
            check(entered.await(5, java.util.concurrent.TimeUnit.SECONDS), "first transaction enters bounded test window");
            secondThread.start();
            firstThread.join(10000);
            secondThread.join(10000);
            check(!firstThread.isAlive() && !secondThread.isAlive() && failures.isEmpty(), "concurrent administrator transactions finish: " + failures);
            check(bothLocked.get(), "deferred state check, snapshot, mutation, save and rollback hold the same Shop monitor");
            check(shared.byId("committed") != null && shared.byId("rolled_back") == null && shared.revision() == 1,
                "failed concurrent rollback cannot erase the other administrator's successful commit");
            Shop disk = new Shop();
            disk.loadFile(directory.resolve("shop.yml").toFile(), Logger.getAnonymousLogger());
            check(disk.byId("committed") != null && disk.byId("rolled_back") == null, "disk and live state agree after concurrent save failure");
            check(!second.holder.current(second.plugin), "successful transaction invalidates other administrator's old editor revision");
        } finally {
            ShopEdit.invalidateAll();
            deleteTree(directory);
        }
    }

    private static boolean persist(Fixture fixture, Shop.State before) throws Exception {
        Method notify = ShopEdit.class.getDeclaredMethod("notifySave", MineVegasCasinoPlugin.class, Player.class, Shop.class, Shop.State.class, String.class);
        notify.setAccessible(true);
        return (boolean) notify.invoke(null, fixture.plugin, fixture.player, fixture.shop, before, "Saved test transaction");
    }

    private static final class Fixture {
        final UUID id = UUID.randomUUID();
        final Shop shop;
        final ShopEdit.ListHolder holder;
        final MineVegasCasinoPlugin plugin;
        final List<String> messages = new ArrayList<>();
        final ArrayDeque<Runnable> tasks = new ArrayDeque<>();
        final PlayerInventory bottom;
        final Inventory top;
        final InventoryView view;
        final Player player;
        ItemStack cursor;
        boolean allowed = true;
        int closes;

        Fixture(Shop shop) throws Exception {
            this.shop = shop;
            holder = new ShopEdit.ListHolder(id, shop);
            bottom = proxy(PlayerInventory.class, (object, method, args) -> {
                if (method.getName().equals("getItemInMainHand")) throw new AssertionError("Main hand must never be read");
                return defaultValue(method.getReturnType());
            });
            top = proxy(Inventory.class, (object, method, args) -> switch (method.getName()) {
                case "getSize" -> 54;
                case "getHolder" -> holder;
                default -> defaultValue(method.getReturnType());
            });
            holder.inventory = top;
            view = proxy(InventoryView.class, (object, method, args) -> switch (method.getName()) {
                case "getTopInventory" -> top;
                case "getBottomInventory" -> bottom;
                case "getCursor" -> cursor;
                case "getPlayer" -> getPlayer();
                case "getInventory" -> (int) args[0] < 0 ? null : (int) args[0] < 54 ? top : bottom;
                case "convertSlot" -> (int) args[0] < 54 ? args[0] : (int) args[0] - 54;
                default -> defaultValue(method.getReturnType());
            });
            player = proxy(Player.class, (object, method, args) -> switch (method.getName()) {
                case "getUniqueId" -> id;
                case "isOnline", "isValid" -> true;
                case "hasPermission" -> allowed;
                case "getInventory" -> bottom;
                case "getOpenInventory" -> view;
                case "sendMessage" -> { messages.add(String.valueOf(args[args.length - 1])); yield null; }
                case "closeInventory" -> { closes++; yield null; }
                default -> defaultValue(method.getReturnType());
            });
            BukkitScheduler scheduler = proxy(BukkitScheduler.class, (object, method, args) -> {
                if (method.getName().equals("runTaskLater")) tasks.add((Runnable) args[1]);
                return defaultValue(method.getReturnType());
            });
            Server server = proxy(Server.class, (object, method, args) -> method.getName().equals("getScheduler") ? scheduler : defaultValue(method.getReturnType()));
            Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
            Field singleton = unsafeClass.getDeclaredField("theUnsafe");
            singleton.setAccessible(true);
            plugin = (MineVegasCasinoPlugin) unsafeClass.getMethod("allocateInstance", Class.class).invoke(singleton.get(null), MineVegasCasinoPlugin.class);
            setField(JavaPlugin.class, plugin, "server", server);
            setField(JavaPlugin.class, plugin, "logger", Logger.getAnonymousLogger());
            setField(MineVegasCasinoPlugin.class, plugin, "shop", shop);
            setField(MineVegasCasinoPlugin.class, plugin, "msg", new Msg(""));
        }

        private Player getPlayer() { return player; }
        InventoryClickEvent click(int raw, ClickType click, InventoryAction action) {
            return new InventoryClickEvent(view, InventoryType.SlotType.CONTAINER, raw, click, action);
        }
        InventoryDragEvent drag(Set<Integer> slots) {
            Map<Integer, ItemStack> targets = new HashMap<>();
            slots.forEach(slot -> targets.put(slot, new Template(1)));
            return new InventoryDragEvent(view, new Template(1), cursor == null ? new Template(8) : cursor, false, targets);
        }
        void flush() { while (!tasks.isEmpty()) tasks.remove().run(); }
    }

    /** Deliberately not CraftItemStack: verifies clone/serialization contracts, not Minecraft's component codec. */
    @org.bukkit.configuration.serialization.SerializableAs("CasinoShopTestTemplate")
    public static final class Template extends ItemStack {
        private int amount;
        private Meta meta = new Meta();
        public Template(int amount) { super(); this.amount = amount; }
        @Override public Material getType() { return Material.PAPER; }
        @Override public int getAmount() { return amount; }
        @Override public boolean isEmpty() { return amount <= 0; }
        @Override public void setAmount(int amount) { this.amount = amount; }
        @Override public int getMaxStackSize() { return 99; }
        @Override public Template clone() { Template copy = new Template(amount); copy.meta = meta.copy(); return copy; }
        @Override public ItemMeta getItemMeta() { return meta.copy().proxy(); }
        @Override public boolean setItemMeta(ItemMeta value) { meta = ((Meta) Proxy.getInvocationHandler(value)).copy(); return true; }
        @Override public boolean equals(Object other) { return other instanceof Template item && amount == item.amount && meta.name.equals(item.meta.name) && meta.lore.equals(item.meta.lore) && meta.extras.equals(item.meta.extras); }
        @Override public int hashCode() { return Objects.hash(amount, meta.name, meta.lore, meta.extras); }
        @Override public Map<String, Object> serialize() {
            Map<String, Object> values = new LinkedHashMap<>();
            values.put("amount", amount);
            values.put("name", GsonComponentSerializer.gson().serialize(meta.name));
            values.put("lore", meta.lore.stream().map(GsonComponentSerializer.gson()::serialize).toList());
            values.put("extras", new LinkedHashMap<>(meta.extras));
            return values;
        }
        public static Template deserialize(Map<String, Object> values) {
            Template item = new Template(((Number) values.get("amount")).intValue());
            item.meta.name = GsonComponentSerializer.gson().deserialize((String) values.get("name"));
            for (Object line : (List<?>) values.get("lore")) item.meta.lore.add(GsonComponentSerializer.gson().deserialize((String) line));
            ((Map<?, ?>) values.get("extras")).forEach((key, value) -> item.meta.extras.put(key.toString(), value.toString()));
            return item;
        }
    }

    private static final class Meta implements InvocationHandler {
        Component name = Component.empty();
        List<Component> lore = new ArrayList<>();
        Map<String, String> extras = new LinkedHashMap<>();
        Meta copy() { Meta copy = new Meta(); copy.name = name; copy.lore = new ArrayList<>(lore); copy.extras = new LinkedHashMap<>(extras); return copy; }
        ItemMeta proxy() { return ShopChecks.proxy(ItemMeta.class, this); }
        @Override public Object invoke(Object object, Method method, Object[] args) {
            if (method.getName().equals("displayName")) {
                if (args == null || args.length == 0) return name;
                name = (Component) args[0];
                return null;
            }
            if (method.getName().equals("lore")) {
                if (args == null || args.length == 0) return new ArrayList<>(lore);
                lore = new ArrayList<>();
                for (Object line : (List<?>) args[0]) lore.add((Component) line);
                return null;
            }
            if (method.getName().equals("clone")) return copy().proxy();
            return defaultValue(method.getReturnType());
        }
    }

    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler));
    }
    private static Object defaultValue(Class<?> type) {
        if (type == boolean.class) return false;
        if (type == int.class) return 0;
        if (type == long.class) return 0L;
        if (type == double.class) return 0.0;
        if (type == float.class) return 0F;
        if (type == byte.class) return (byte) 0;
        if (type == short.class) return (short) 0;
        if (type == char.class) return (char) 0;
        return null;
    }
    private static void setField(Class<?> owner, Object target, String name, Object value) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }
    private static void deleteTree(Path directory) throws Exception {
        try (var files = Files.walk(directory)) {
            for (Path file : files.sorted(java.util.Comparator.reverseOrder()).toList()) Files.deleteIfExists(file);
        }
    }
    private static void check(boolean condition, String scenario) {
        checks++;
        if (!condition) throw new AssertionError(scenario);
    }
}
