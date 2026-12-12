package com.minevegascasino.plugin.command;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

/** Bukkit-independent command vocabulary, routing, permissions, and completion. */
public final class SlotCommands {
   public static final String USE_PERMISSION = "minevegascasino.use";
   public static final String ADMIN_PERMISSION = "minevegascasino.admin";
   public static final String PANEL_PERMISSION = "minevegascasino.admin.panel";

   private SlotCommands() {
   }

   public record Access(boolean player, boolean use, boolean admin, boolean statsPublic) {
   }

   public enum Denial {
      NONE, USE, ADMIN, PRIVATE_STATS, PLAYER_ONLY
   }

   private enum Permission {
      ANY, USE, ADMIN, TOTALS
   }

   private interface Token {
      List<String> spellings();
   }

   public enum Action implements Token {
      HELP(Permission.ANY, false, "帮助", "help", "?"),
      BET(Permission.USE, true, "下注", "bet"),
      RATE(Permission.USE, false, "回报率", "rate", "rtp"),
      STATS(Permission.TOTALS, false, "总账", "stats", "stat", "盈亏", "profit"),
      STATS_TODAY(Permission.TOTALS, false, "今日", "today"),
      STATS_ME(Permission.USE, true, "我的", "me", "我"),
      STATS_OTHER(Permission.ADMIN, false),
      POINTS(Permission.USE, true, "积分", "points", "shop", "商店", "兑换"),
      POINTS_ME(Permission.USE, true, "我的", "me", "我"),
      POINTS_EDIT(Permission.ADMIN, true, "编辑", "edit", "editor", "管理"),
      POINTS_LOOK(Permission.ADMIN, false, "查询", "look", "check", "查"),
      POINTS_GIVE(Permission.ADMIN, false, "发放", "give", "add", "给"),
      POINTS_TAKE(Permission.ADMIN, false, "扣除", "take", "remove", "扣"),
      POINTS_SET(Permission.ADMIN, false, "设置", "set", "设"),
      POINTS_USAGE(Permission.ADMIN, false),
      ADMIN(Permission.ADMIN, false, "管理", "admin"),
      ADMIN_HELP(Permission.ADMIN, false, "帮助", "help", "?"),
      PANEL(Permission.ADMIN, true, "面板", "panel", "gui"),
      FACTOR(Permission.ADMIN, false, "倍率", "factor", "multiplier"),
      RENAME(Permission.ADMIN, false, "重命名", "rename", "改名"),
      CREATE(Permission.ADMIN, true, "创建", "create"),
      REMOVE(Permission.ADMIN, false, "删除", "remove"),
      LIST(Permission.ADMIN, false, "列表", "list"),
      ODDS(Permission.ADMIN, false, "赔率", "odds"),
      ENTITIES(Permission.ADMIN, false, "实体", "entities", "ent"),
      DOCTOR(Permission.ADMIN, false, "体检", "doctor", "diag"),
      DEBUG(Permission.ADMIN, false, "调试", "debug"),
      SHOP(Permission.ADMIN, true, "商店", "shop", "store", "兑换"),
      RELOAD(Permission.ADMIN, false, "重载", "reload", "重启配置");

      private final Permission permission;
      private final boolean playerOnly;
      private final List<String> spellings;

      Action(Permission permission, boolean playerOnly, String... spellings) {
         this.permission = permission;
         this.playerOnly = playerOnly;
         this.spellings = List.of(spellings);
      }

      @Override
      public List<String> spellings() {
         return this.spellings;
      }
   }

   public enum GameType implements Token {
      SLOT("老虎机", "slot"),
      WHEEL("财富轮盘", "wheel", "轮盘", "fortune"),
      DERBY("鸭子赛跑", "derby", "鸭子", "duck"),
      PLINKO("弹珠机", "plinko", "弹珠"),
      ROULETTE("轮盘赌桌", "roulette", "轮盘桌", "赌桌"),
      BLACKJACK("二十一点", "blackjack", "21点", "21"),
      POKER("扑克桌", "poker", "pokerholdem", "扑克", "德州"),
      SICBO("皇家骰宝", "sicbo", "骰宝", "royalsicbo", "royal-sic-bo"),
      MINES("金库雷阵", "mines", "雷阵", "vaultmines", "vault-mines"),
      SCRATCH("豪运刮金", "scratch", "刮金", "goldenscratch", "golden-scratch"),
      PRESSDICE("骰王争霸", "pressdice", "骰王", "dicecrown", "dice-crown"),
      MEMORY("王牌配对", "memory", "配对", "royalpairs", "royal-pairs"),
      VOYAGE("赌城航线", "voyage", "航线", "casinovoyage", "casino-voyage");

      private final List<String> spellings;

      GameType(String... spellings) {
         this.spellings = List.of(spellings);
      }

      @Override
      public List<String> spellings() {
         return this.spellings;
      }
   }

   public enum DebugAction implements Token {
      LIST("列表", "list"), OFF("取消", "off"), CLEAR("清空", "clear"), TARGET;

      private final List<String> spellings;

      DebugAction(String... spellings) {
         this.spellings = List.of(spellings);
      }

      @Override
      public List<String> spellings() {
         return this.spellings;
      }
   }

   private enum Option implements Token {
      CLEAN("清理", "fix", "清"),
      MAX("最高", "max", "必中"),
      FOLLOW("跟注", "hit", "押");

      private final List<String> spellings;

      Option(String... spellings) {
         this.spellings = List.of(spellings);
      }

      @Override
      public List<String> spellings() {
         return this.spellings;
      }
   }

   private static final List<Action> ROOTS = List.of(Action.BET, Action.RATE, Action.STATS, Action.POINTS, Action.ADMIN, Action.HELP);
   private static final List<Action> ADMIN_ACTIONS = List.of(
      Action.CREATE, Action.REMOVE, Action.LIST, Action.ODDS, Action.ENTITIES, Action.DOCTOR, Action.DEBUG, Action.SHOP, Action.RELOAD, Action.FACTOR, Action.RENAME, Action.PANEL, Action.ADMIN_HELP
   );
   private static final List<Action> STATS_ACTIONS = List.of(Action.STATS_TODAY, Action.STATS_ME);
   private static final List<Action> POINTS_ACTIONS = List.of(
      Action.POINTS_ME, Action.POINTS_EDIT, Action.POINTS_LOOK, Action.POINTS_GIVE, Action.POINTS_TAKE, Action.POINTS_SET
   );

   public static Action resolve(String[] args) {
      Action root = lookup(ROOTS, argument(args, 0), Action.HELP);
      String second = argument(args, 1);
      if (second.isEmpty()) {
         return root;
      }
      return switch (root) {
         case ADMIN -> lookup(ADMIN_ACTIONS, second, Action.ADMIN);
         case POINTS -> lookup(POINTS_ACTIONS, second, Action.POINTS_USAGE);
         case STATS -> lookup(STATS_ACTIONS, second, Action.STATS_OTHER);
         default -> root;
      };
   }

   public static Denial denial(Action action, Access access) {
      Denial permissionDenial = switch (action.permission) {
         case ANY -> Denial.NONE;
         case USE -> access.use ? Denial.NONE : Denial.USE;
         case ADMIN -> access.admin ? Denial.NONE : Denial.ADMIN;
         case TOTALS -> access.admin ? Denial.NONE : !access.statsPublic ? Denial.PRIVATE_STATS : access.use ? Denial.NONE : Denial.USE;
      };
      if (permissionDenial != Denial.NONE) {
         return permissionDenial;
      }
      return action.playerOnly && !access.player ? Denial.PLAYER_ONLY : Denial.NONE;
   }

   public static boolean allowed(Action action, Access access) {
      return denial(action, access) == Denial.NONE;
   }

   public static GameType gameType(String token) {
      return lookup(Arrays.asList(GameType.values()), token, null);
   }

   public static boolean cleanEntities(String token) {
      return Option.CLEAN.spellings.contains(fold(token));
   }

   public static DebugAction debugAction(String token) {
      return lookup(Arrays.asList(DebugAction.values()), token, DebugAction.TARGET);
   }

   public static String debugTarget(String token) {
      String normalized = fold(token.trim());
      if (Option.MAX.spellings.contains(normalized)) {
         return "max";
      }
      if (Option.FOLLOW.spellings.contains(normalized)) {
         return "hit";
      }
      return token;
   }

   /** Dynamic names are read only after checking the specific permission and argument position. */
   public static List<String> complete(
      String[] args, Access access, Supplier<? extends Iterable<String>> betAmounts,
      Supplier<? extends Iterable<String>> playerNames, Supplier<? extends Iterable<String>> machineNames
   ) {
      if (args.length == 0) {
         return List.of();
      }
      String prefix = fold(args[args.length - 1]);
      LinkedHashSet<String> results = new LinkedHashSet<>();
      if (args.length == 1) {
         for (Action root : ROOTS) {
            boolean visible = switch (root) {
               case HELP -> access.use || access.admin;
               case STATS -> allowed(root, access) || allowed(Action.STATS_ME, access);
               case POINTS -> allowed(root, access) || access.admin;
               default -> allowed(root, access);
            };
            if (visible) {
               add(results, root, prefix);
            }
         }
         return List.copyOf(results);
      }

      Action root = lookup(ROOTS, args[0], Action.HELP);
      if (args.length == 2) {
         switch (root) {
            case RATE -> {
               if (allowed(root, access)) addNames(results, List.of("明细", "machines"), prefix);
            }
            case BET -> {
               if (allowed(root, access)) {
                  addNames(results, betAmounts.get(), prefix);
               }
            }
            case STATS -> {
               addAllowed(results, STATS_ACTIONS, access, prefix);
               if (allowed(Action.STATS_OTHER, access)) {
                  for (String player : playerNames.get()) {
                     if (lookup(STATS_ACTIONS, player, null) == null) {
                        addName(results, player, prefix);
                     }
                  }
               }
            }
            case POINTS -> addAllowed(results, POINTS_ACTIONS, access, prefix);
            case ADMIN -> addAllowed(results, ADMIN_ACTIONS, access, prefix);
            default -> {
            }
         }
         return List.copyOf(results);
      }

      Action action = resolve(args);
      if (!allowed(action, access)) {
         return List.of();
      }
      if (args.length == 3) {
         switch (action) {
            case POINTS_LOOK, POINTS_GIVE, POINTS_TAKE, POINTS_SET -> addNames(results, playerNames.get(), prefix);
            case CREATE -> {
               if (prefix.isEmpty()) {
                  String name = "新机台";
                  java.util.Set<String> occupied = new java.util.HashSet<>();
                  machineNames.get().forEach(value -> occupied.add(fold(value)));
                  for (int number = 2; occupied.contains(fold(name)); number++) name = "新机台" + number;
                  results.add(name);
               }
            }
            case REMOVE, FACTOR, RENAME -> addNames(results, machineNames.get(), prefix);
            case ENTITIES -> add(results, Option.CLEAN, prefix);
            case DEBUG -> {
               for (DebugAction mode : DebugAction.values()) {
                  add(results, mode, prefix);
               }
               for (String player : playerNames.get()) {
                  if (debugAction(player) == DebugAction.TARGET) {
                     addName(results, player, prefix);
                  }
               }
            }
            default -> {
            }
         }
      } else if (args.length == 4) {
         if (action == Action.FACTOR) addNames(results, List.of("0", "0.5", "1", "1.5", "2", "10"), prefix);
         if (action == Action.CREATE && !args[2].isEmpty()) {
            for (GameType type : GameType.values()) {
               add(results, type, prefix);
            }
         } else if (action == Action.DEBUG && !args[2].isEmpty()) {
            switch (debugAction(args[2])) {
               case OFF -> addNames(results, playerNames.get(), prefix);
               case TARGET -> addNames(results, machineNames.get(), prefix);
               default -> {
               }
            }
         }
      } else if (args.length == 5 && action == Action.DEBUG && !args[2].isEmpty() && !args[3].isEmpty()
         && debugAction(args[2]) == DebugAction.TARGET) {
         add(results, Option.MAX, prefix);
         add(results, Option.FOLLOW, prefix);
      }
      return List.copyOf(results);
   }

   private static void addAllowed(LinkedHashSet<String> output, List<Action> actions, Access access, String prefix) {
      for (Action action : actions) {
         if (allowed(action, access)) {
            add(output, action, prefix);
         }
      }
   }

   private static void add(LinkedHashSet<String> output, Token token, String prefix) {
      List<String> spellings = token.spellings();
      if (!spellings.isEmpty()) {
         if (prefix.isEmpty()) {
            output.add(spellings.getFirst());
         } else {
            addNames(output, spellings, prefix);
         }
      }
   }

   private static void addNames(LinkedHashSet<String> output, Iterable<String> values, String prefix) {
      for (String value : values) {
         addName(output, value, prefix);
      }
   }

   private static void addName(LinkedHashSet<String> output, String value, String prefix) {
      if (fold(value).startsWith(prefix)) {
         output.add(value);
      }
   }

   private static <T extends Token> T lookup(List<T> tokens, String value, T fallback) {
      String normalized = fold(value);
      for (T token : tokens) {
         if (token.spellings().contains(normalized)) {
            return token;
         }
      }
      return fallback;
   }

   private static String argument(String[] args, int index) {
      return index < args.length ? args[index] : "";
   }

   private static String fold(String token) {
      return token.toLowerCase(Locale.ROOT);
   }
}
