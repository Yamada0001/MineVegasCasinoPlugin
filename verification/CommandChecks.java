import com.minevegascasino.plugin.command.HelpLinks;
import com.minevegascasino.plugin.machine.Machine;
import com.minevegascasino.plugin.command.SlotCommands;
import com.minevegascasino.plugin.command.SlotCommands.Access;
import com.minevegascasino.plugin.command.SlotCommands.Action;
import com.minevegascasino.plugin.command.SlotCommands.DebugAction;
import com.minevegascasino.plugin.command.SlotCommands.Denial;
import com.minevegascasino.plugin.command.SlotCommands.GameType;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Supplier;

public final class CommandChecks {
   private static final Access PLAYER = new Access(true, true, false, false);
   private static final Access PUBLIC_PLAYER = new Access(true, true, false, true);
   private static final Access RESTRICTED = new Access(true, false, false, true);
   private static final Access ADMIN = new Access(true, false, true, false);
   private static final Access CONSOLE = new Access(false, true, true, false);
   private static final Access UNPRIVILEGED_CONSOLE = new Access(false, true, false, false);
   private static int checks;

   public static void main(String[] args) throws ReflectiveOperationException {
      Locale previous = Locale.getDefault();
      try {
         Locale.setDefault(Locale.forLanguageTag("tr-TR"));
         aliases();
         rateReports();
         permissions();
         completions();
         helpEntries();
      } finally {
         Locale.setDefault(previous);
      }
      System.out.println("CommandChecks: " + checks + " checks passed");
   }

   @SuppressWarnings("unchecked")
   private static void rateReports() throws ReflectiveOperationException {
      var method = com.minevegascasino.plugin.command.CmdSlot.class.getDeclaredMethod("rateLines", Iterable.class, boolean.class, int.class);
      method.setAccessible(true);
      var machines = new java.util.ArrayList<Machine>();
      for (var kind : Machine.Kind.values()) {
         Machine machine = new Machine(kind, "unit-" + kind.key() + "!", "world", 0, 0, 0, 0);
         machine.moneyIn = 100;
         machine.moneyOut = 50;
         machine.spins = 1;
         machines.add(machine);
      }
      var extra = new Machine(Machine.Kind.MEMORY, "unit-extra!", "world", 1, 0, 0, 0);
      extra.moneyIn = 100;
      extra.moneyOut = 150;
      extra.spins = 2;
      machines.add(extra);
      machines.add(new Machine(Machine.Kind.VOYAGE, "unit-idle!", "world", 2, 0, 0, 0));
      var summary = (List<String>) method.invoke(null, machines, false, 1);
      check(Machine.Kind.values().length + 3, summary.size(), "all kinds + title, server, hint");
      for (var kind : Machine.Kind.values()) {
         check(true, summary.stream().anyMatch(line -> line.contains(kind.displayName())), "Missing " + kind);
      }
      check(true, summary.get(1).contains(extra.kind.displayName()) && summary.get(1).contains("100.0%"), "Weighted returns by type");
      check(true, summary.get(summary.size() - 2).contains("57.1%"), "Server total includes arcade wagers");
      var details = new java.util.ArrayList<>((List<String>) method.invoke(null, machines, true, 1));
      details.addAll((List<String>) method.invoke(null, machines, true, 2));
      for (var machine : machines) check(1L, details.stream().filter(line -> line.contains(machine.name)).count(), "Duplicate or missing " + machine.name);
      check(1, ((List<String>) method.invoke(null, machines, true, Integer.MAX_VALUE)).size(), "Invalid page");
      check(Machine.Kind.values().length + 2, ((List<String>) method.invoke(null, List.of(), false, 1)).size(), "Unplayed kinds");
   }

   private static void aliases() {
      route(Action.HELP, "", "help", "帮助", "not-a-command");
      route(Action.BET, "", "下注", "bet", "BET");
      route(Action.RATE, "", "回报率", "rate", "rtp");
      route(Action.STATS, "", "总账", "stats", "stat", "盈亏", "profit");
      route(Action.POINTS, "", "积分", "points", "shop", "商店", "兑换");
      route(Action.ADMIN, "", "管理", "admin", "ADMIN");
      route(Action.ADMIN, "管理", "不存在");
      route(Action.CREATE, "admin", "创建", "create");
      route(Action.REMOVE, "管理", "删除", "remove");
      route(Action.LIST, "ADMIN", "列表", "list", "LIST");
      route(Action.ODDS, "admin", "赔率", "odds");
      route(Action.ENTITIES, "admin", "实体", "entities", "ent");
      route(Action.DOCTOR, "admin", "体检", "doctor", "diag");
      route(Action.DEBUG, "admin", "调试", "debug");
      route(Action.SHOP, "admin", "商店", "shop", "store", "兑换");
      route(Action.RELOAD, "admin", "重载", "reload");
      route(Action.POINTS_ME, "商店", "我的", "我", "me");
      route(Action.POINTS_EDIT, "兑换", "edit", "EDITOR", "编辑", "管理");
      route(Action.POINTS_LOOK, "points", "查询", "look", "check", "查");
      route(Action.POINTS_GIVE, "shop", "发放", "give", "add", "给");
      route(Action.POINTS_TAKE, "points", "扣除", "take", "remove", "扣");
      route(Action.POINTS_SET, "points", "设置", "set", "设");
      route(Action.POINTS_USAGE, "points", "invalid");
      route(Action.STATS_TODAY, "profit", "today", "今日");
      route(Action.STATS_ME, "盈亏", "我的", "me", "我");
      route(Action.STATS_OTHER, "stats", "PlayerOne");
      type(GameType.SLOT, "老虎机", "slot");
      type(GameType.WHEEL, "财富轮盘", "wheel", "轮盘", "fortune");
      type(GameType.DERBY, "鸭子赛跑", "derby", "鸭子", "duck");
      type(GameType.PLINKO, "弹珠机", "PLINKO", "弹珠");
      type(GameType.ROULETTE, "轮盘赌桌", "roulette", "轮盘桌", "赌桌");
      type(GameType.BLACKJACK, "二十一点", "blackjack", "21点", "21");
      type(GameType.POKER, "扑克桌", "poker", "pokerholdem", "扑克", "德州");
      type(null, "unknown", "");
      for (String token : List.of("最高", "MAX", "必中")) {
         check("max", SlotCommands.debugTarget(token), token);
      }
      for (String token : List.of("跟注", "HIT", "押")) {
         check("hit", SlotCommands.debugTarget(token), token);
      }
      for (String token : List.of("1", "红", "red", "MySymbol")) {
         check(token, SlotCommands.debugTarget(token), token);
      }
      for (String token : List.of("清理", "清", "FIX")) {
         check(true, SlotCommands.cleanEntities(token), token);
      }
      check(false, SlotCommands.cleanEntities("unknown"), "unknown entity option");
      for (String token : List.of("list", "列表", "off", "取消", "clear", "清空")) {
         DebugAction expected = switch (token) {
            case "list", "列表" -> DebugAction.LIST;
            case "off", "取消" -> DebugAction.OFF;
            default -> DebugAction.CLEAR;
         };
         check(expected, SlotCommands.debugAction(token), token);
      }
   }

   private static void permissions() {
      for (Action playerAction : List.of(Action.BET, Action.RATE, Action.POINTS, Action.POINTS_ME, Action.STATS_ME)) {
         check(Denial.USE, SlotCommands.denial(playerAction, RESTRICTED), "restricted " + playerAction);
         check(Denial.USE, SlotCommands.denial(playerAction, ADMIN), "admin without use " + playerAction);
         check(Denial.NONE, SlotCommands.denial(playerAction, PLAYER), "player " + playerAction);
      }
      for (Action adminAction : List.of(Action.ADMIN, Action.RELOAD, Action.DEBUG, Action.CREATE, Action.SHOP,
         Action.STATS_OTHER, Action.POINTS_LOOK, Action.POINTS_GIVE, Action.POINTS_TAKE, Action.POINTS_SET, Action.POINTS_EDIT)) {
         check(Denial.ADMIN, SlotCommands.denial(adminAction, PUBLIC_PLAYER), "non-admin " + adminAction);
         check(Denial.NONE, SlotCommands.denial(adminAction, ADMIN), "admin without use " + adminAction);
      }
      for (Action totals : List.of(Action.STATS, Action.STATS_TODAY)) {
         check(Denial.PRIVATE_STATS, SlotCommands.denial(totals, PLAYER), "private " + totals);
         check(Denial.NONE, SlotCommands.denial(totals, PUBLIC_PLAYER), "public " + totals);
         check(Denial.USE, SlotCommands.denial(totals, RESTRICTED), "public without use " + totals);
         check(Denial.NONE, SlotCommands.denial(totals, ADMIN), "private admin without use " + totals);
         check(Denial.NONE, SlotCommands.denial(totals, CONSOLE), "private console " + totals);
         check(Denial.PRIVATE_STATS, SlotCommands.denial(totals, UNPRIVILEGED_CONSOLE), "private unprivileged console " + totals);
      }
      for (Action playerOnly : List.of(Action.BET, Action.STATS_ME, Action.POINTS, Action.POINTS_ME, Action.POINTS_EDIT, Action.CREATE, Action.SHOP)) {
         check(Denial.PLAYER_ONLY, SlotCommands.denial(playerOnly, CONSOLE), "console " + playerOnly);
      }
      check(Denial.NONE, SlotCommands.denial(Action.RATE, CONSOLE), "console rate");
   }

   private static void completions() {
      suggestions(PLAYER, List.of("下注", "回报率", "总账", "积分", "帮助"), "");
      suggestions(PLAYER, List.of("rate"), "RA");
      suggestions(PLAYER, List.of("machines"), "rtp", "m");
      suggestions(PLAYER, List.of("明细"), "回报率", "明");
      suggestions(PLAYER, List.of("100"), "BET", "1");
      suggestions(PLAYER, List.of("我的"), "profit", "");
      suggestions(PLAYER, List.of("me"), "盈亏", "M");
      suggestions(PLAYER, List.of("我的"), "兑换", "");
      suggestions(PUBLIC_PLAYER, List.of("今日", "我的"), "stats", "");
      suggestions(RESTRICTED, List.of(), "");
      suggestions(RESTRICTED, List.of(), "bet", "");
      suggestions(RESTRICTED, List.of(), "stats", "");
      suggestions(RESTRICTED, List.of(), "积分", "");
      suggestions(ADMIN, List.of("总账", "积分", "管理", "帮助"), "");
      suggestions(ADMIN, List.of("今日", "Alice", "Bob", "List", "Off", "Clear"), "总账", "");
      suggestions(ADMIN, List.of("编辑", "查询", "发放", "扣除", "设置"), "shop", "");
      suggestions(ADMIN, List.of("Alice"), "商店", "CHECK", "a");
      suggestions(ADMIN, List.of(), "points", "editor", "");
      suggestions(CONSOLE, List.of("查询", "发放", "扣除", "设置"), "points", "");
      suggestions(CONSOLE, List.of("删除", "列表", "赔率", "实体", "体检", "调试", "重载", "倍率", "重命名", "帮助"), "管理", "");
      suggestions(ADMIN, List.of("老虎机", "财富轮盘", "鸭子赛跑", "弹珠机", "轮盘赌桌", "二十一点", "扑克桌",
         "皇家骰宝", "金库雷阵", "豪运刮金", "骰王争霸", "王牌配对", "赌城航线"), "管理", "create", "新机台", "");
      suggestions(ADMIN, List.of("poker", "pokerholdem"), "ADMIN", "创建", "新机台", "PO");
      suggestions(ADMIN, List.of("旧机台"), "管理", "REMOVE", "旧");
      suggestions(ADMIN, List.of("清理"), "admin", "ent", "");
      suggestions(ADMIN, List.of("列表", "取消", "清空", "Alice", "Bob", "Today", "Me"), "管理", "调试", "");
      suggestions(ADMIN, List.of("Bob"), "admin", "DEBUG", "取消", "b");
      suggestions(ADMIN, List.of("旧机台"), "管理", "debug", "Alice", "旧");
      suggestions(ADMIN, List.of("最高", "跟注"), "admin", "调试", "Alice", "旧机台", "");
      suggestions(ADMIN, List.of("hit"), "admin", "debug", "Alice", "旧机台", "HI");
      suggestions(ADMIN, List.of(), "管理", "调试", "列表", "");
      suggestions(ADMIN, List.of(), "管理", "调试", "clear", "");
      suggestions(ADMIN, List.of(), "管理", "调试", "off", "Alice", "");
      suggestions(ADMIN, List.of(), "管理", "调试", "Alice", "旧机台", "最高", "");
      Supplier<List<String>> unexpected = () -> { throw new AssertionError("Denied completion read private data"); };
      for (String[] args : List.of(
         new String[0], new String[]{"admin", "debug", ""}, new String[]{"管理", "调试", "Alice", ""},
         new String[]{"admin", "调试", "off", ""}, new String[]{"管理", "debug", "Alice", "旧机台", ""},
         new String[]{"admin", "remove", ""}, new String[]{"shop", "look", ""}, new String[]{"兑换", "给", ""})) {
         check(List.of(), SlotCommands.complete(args, PLAYER, unexpected, unexpected, unexpected), List.of(args).toString());
      }
   }

   private static void helpEntries() {
      check(List.of(Action.BET, Action.RATE, Action.STATS_ME, Action.POINTS),
         HelpLinks.playerEntries(PLAYER).stream().map(HelpLinks.Entry::action).toList(), "private player help");
      check(List.of(), HelpLinks.adminEntries(PLAYER, true), "player sees no admin help");
      check(List.of(), HelpLinks.pointsEntries(PLAYER), "player sees no points administration");
      check(false, HelpLinks.adminEntries(ADMIN, false).stream().anyMatch(entry -> entry.action() == Action.PANEL),
         "panel permission filters help");
      check(true, HelpLinks.adminEntries(ADMIN, true).stream().anyMatch(entry -> entry.action() == Action.PANEL),
         "permitted panel is discoverable");
      for (int bits = 0; bits < 16; bits++) {
         Access access = new Access((bits & 1) != 0, (bits & 2) != 0, (bits & 4) != 0, (bits & 8) != 0);
         var entries = new java.util.ArrayList<>(HelpLinks.playerEntries(access));
         entries.addAll(HelpLinks.adminEntries(access, true));
         entries.addAll(HelpLinks.pointsEntries(access));
         for (HelpLinks.Entry entry : entries) {
            check(true, SlotCommands.allowed(entry.action(), access), "help permission " + entry);
            check(true, entry.command().startsWith("/slot "), "help command root " + entry);
            String suffix = switch (entry.action()) {
               case BET -> "100";
               case CREATE -> "NewTable slot";
               case REMOVE -> "OldTable";
               case FACTOR -> "OldTable 1";
               case POINTS_LOOK, STATS_OTHER -> "Alice";
               case POINTS_GIVE, POINTS_TAKE, POINTS_SET -> "Alice 5";
               default -> "";
            };
            String filled = entry.command() + suffix;
            check(entry.action(), SlotCommands.resolve(filled.substring("/slot ".length()).trim().split(" +")),
               "suggestion fills the correct action " + entry.key());
            check(false, entry.command().contains("<") || entry.command().contains("|") || entry.command().contains("\n"),
               "suggestion contains only real argument prefixes " + entry.key());
         }
         if (!access.player()) {
            check(false, entries.stream().anyMatch(entry -> List.of(Action.CREATE, Action.PANEL, Action.POINTS_EDIT).contains(entry.action())),
               "console help excludes game-only interfaces");
         }
      }
      for (HelpLinks.Entry entry : HelpLinks.pointsEntries(ADMIN)) {
         if (entry.action() == Action.POINTS_TAKE) check("/slot 积分 扣除 ", entry.command(), "take does not suggest give");
         if (entry.action() == Action.POINTS_SET) check("/slot 积分 设置 ", entry.command(), "set does not suggest give");
      }
   }

   private static void route(Action expected, String root, String... tokens) {
      for (String token : tokens) {
         String[] args = root.isEmpty() ? (token.isEmpty() ? new String[0] : new String[]{token}) : new String[]{root, token};
         check(expected, SlotCommands.resolve(args), List.of(args).toString());
      }
   }

   private static void type(GameType expected, String... tokens) {
      for (String token : tokens) {
         check(expected, SlotCommands.gameType(token), token);
      }
   }

   private static void suggestions(Access access, List<String> expected, String... args) {
      check(expected, SlotCommands.complete(args, access, () -> List.of("100", "250"),
         () -> List.of("Alice", "Bob", "Today", "Me", "List", "Off", "Clear", "Alice"),
         () -> List.of("旧机台", "Wheel01")), List.of(args).toString());
   }

   private static void check(Object expected, Object actual, String label) {
      if (!Objects.equals(expected, actual)) {
         throw new AssertionError(label + ": expected " + expected + ", got " + actual);
      }
      checks++;
   }
}
