package com.minevegascasino.plugin.games.arcade.core;

import com.minevegascasino.plugin.games.arcade.core.ArcadeGame.Action;
import com.minevegascasino.plugin.games.arcade.core.ArcadeGame.Cell;
import com.minevegascasino.plugin.games.arcade.core.ArcadeGame.Outcome;
import com.minevegascasino.plugin.games.arcade.core.ArcadeGame.Prize;
import com.minevegascasino.plugin.games.arcade.core.ArcadeGame.Snapshot;
import com.minevegascasino.plugin.games.arcade.core.ArcadeGame.Type;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Finite dependency-free checks: run with --release 21 -Xlint:all -Werror. */
public final class ArcadeCoreChecks {
    private static int checks;
    private static final Rules DEFAULTS = Rules.defaults();

    private ArcadeCoreChecks() { }

    public static void main(String[] arguments) {
        checkRulesAndPrizes();
        checkSicbo();
        checkScratch();
        checkMines();
        checkPressDice();
        checkMemory();
        checkVoyage();
        checkInvalidAndImmutable();
        checkConfiguredRules();
        checkFiniteSeeds();
        System.out.println("ArcadeCoreChecks PASS: " + checks + " checks; six engines; seats 1/2/3/4; Java 21 strict lint");
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static void throwsType(Class<? extends RuntimeException> expected, Runnable operation) {
        checks++;
        try {
            operation.run();
        } catch (RuntimeException failure) {
            if (expected.isInstance(failure)) {
                return;
            }
            throw new AssertionError("Expected " + expected.getName() + ", got " + failure, failure);
        }
        throw new AssertionError("Expected " + expected.getName());
    }

    private static ArcadeGame game(Type type, int seats, long seed) {
        return ArcadeGames.create(type, seats, seed, DEFAULTS, 0);
    }

    private static Snapshot view(ArcadeGame game) {
        return game.snapshot(-1);
    }

    private static void move(ArcadeGame game, int seat, Action action, int choice) {
        check(game.act(seat, view(game).version(), action, choice), "Expected legal " + action);
    }

    private static int number(Snapshot snapshot, String name) {
        Long value = snapshot.numbers().get(name);
        if (value == null) {
            throw new AssertionError("Missing public number " + name);
        }
        return Math.toIntExact(value);
    }

    private static void frozen(ArcadeGame game, int seat, long version, Action action, int choice) {
        Snapshot before = view(game);
        Outcome result = game.outcome();
        check(!game.act(seat, version, action, choice), "Invalid action must fail");
        check(before.equals(view(game)), "Invalid action mutated state");
        check(result == game.outcome(), "Invalid action changed result identity");
    }

    private static void finishWithComputers(ArcadeGame game, int budget) {
        int actions = 0;
        while (!view(game).over()) {
            Snapshot snapshot = view(game);
            int actor = snapshot.currentSeat();
            if (actor < 0) {
                actor = snapshot.pendingSeats().stream().min(Integer::compareTo).orElseThrow();
            }
            check(game.computerMove(actor, snapshot.version()), "Computer must make legal public-information move");
            actions++;
            check(actions <= budget, "Computer game exceeded finite action budget");
        }
        Outcome result = game.outcome();
        check(result != null && result == game.outcome(), "Outcome must be immutable and cached");
        check(view(game).pendingSeats().isEmpty(), "Completed game cannot have pending players");
        Snapshot ended = view(game);
        game.timeout(ended.version());
        check(ended.equals(view(game)), "Completed timeout mutated game");
        check(!game.computerMove(0, ended.version()), "Completed computer move must fail");
    }

    private static void checkRulesAndPrizes() {
        check(DEFAULTS.equals(new Rules(5, 48, 8, 3, 8, 96, 3, 8, 8, 2, 30)), "Rule defaults");
        throwsType(IllegalArgumentException.class, () -> new Rules(0, 48, 8));
        throwsType(IllegalArgumentException.class, () -> new Rules(5, 7, 8));
        throwsType(IllegalArgumentException.class, () -> new Rules(5, 48, 9));
        throwsType(IllegalArgumentException.class, () -> new Rules(5, 48, 8, 10, 16, 96, 3, 8, 8, 2, 30));
        throwsType(IllegalArgumentException.class, () -> new Rules(5, 48, 8, 3, 8, 101, 3, 8, 8, 2, 30));
        throwsType(IllegalArgumentException.class, () -> new Rules(5, 48, 8, 3, 8, 96, 7, 8, 8, 2, 30));
        throwsType(IllegalArgumentException.class, () -> new Rules(5, 48, 8, 3, 8, 96, 3, 13, 8, 2, 30));
        throwsType(IllegalArgumentException.class, () -> new Rules(5, 48, 8, 3, 8, 96, 3, 8, 17, 2, 30));
        throwsType(IllegalArgumentException.class, () -> new Rules(5, 48, 8, 3, 8, 96, 3, 8, 8, 101, 30));
        throwsType(IllegalArgumentException.class, () -> new Rules(5, 48, 8, 3, 8, 96, 3, 8, 8, 2, 1001));
        Prize fraction = new Prize(BigInteger.valueOf(6), BigInteger.valueOf(4), false);
        check(fraction.numerator().equals(BigInteger.valueOf(3)), "Prize canonical numerator");
        check(fraction.denominator().equals(BigInteger.valueOf(2)), "Prize canonical denominator");
        check(fraction.basePay(3) == 4, "Prize exact floor");
        check(new Prize(BigInteger.ONE, BigInteger.ONE, true).basePay(Long.MAX_VALUE) == Long.MAX_VALUE, "Exact refund");
        check(new Prize(BigInteger.valueOf(Long.MAX_VALUE), BigInteger.valueOf(Long.MAX_VALUE), false)
                .basePay(Long.MAX_VALUE) == Long.MAX_VALUE, "No intermediate long overflow");
        throwsType(ArithmeticException.class, () -> Prize.multiple(2).basePay(Long.MAX_VALUE));
        throwsType(IllegalArgumentException.class, () -> fraction.basePay(-1));
        throwsType(IllegalArgumentException.class, () -> new Prize(BigInteger.ONE, BigInteger.ZERO, false));
        throwsType(IllegalArgumentException.class, () -> new Prize(BigInteger.ZERO, BigInteger.ONE, true));
        for (Type type : Type.values()) {
            check(type.competitive() == (type == Type.PRESSDICE || type == Type.MEMORY || type == Type.VOYAGE), "Competitive flags");
            throwsType(IllegalArgumentException.class, () -> game(type, 0, 0));
            throwsType(IllegalArgumentException.class, () -> game(type, 5, 0));
            if (type.competitive()) {
                throwsType(IllegalArgumentException.class, () -> game(type, 1, 0));
            } else {
                throwsType(IllegalArgumentException.class, () -> game(type, 2, 0));
            }
        }
    }

    private static void checkSicbo() {
        int[] winners = new int[3];
        int outcomes = 0;
        for (int first = 1; first <= 6; first++) {
            for (int second = 1; second <= 6; second++) {
                for (int third = 1; third <= 6; third++) {
                    outcomes++;
                    boolean triple = first == second && second == third;
                    for (int selection = 0; selection < 3; selection++) {
                        int multiplier = SicboGame.multiplier(selection, first, second, third, DEFAULTS);
                        boolean expected = selection == 2 ? triple : !triple
                                && (selection == 0 ? first + second + third <= 10 : first + second + third >= 11);
                        check(multiplier == (expected ? selection == 2 ? 30 : 2 : 0), "Sicbo exact outcome table");
                        if (multiplier > 0) {
                            winners[selection]++;
                        }
                    }
                }
            }
        }
        check(outcomes == 216 && winners[0] == 105 && winners[1] == 105 && winners[2] == 6, "Sicbo 216 outcomes");
        Set<String> observed = new HashSet<>();
        for (int seed = 0; seed < 5000; seed++) {
            ArcadeGame engine = ArcadeGames.create(Type.SICBO, 1, seed, DEFAULTS, seed % 3);
            check(view(engine).cells().stream().allMatch(cell -> cell.symbol().equals("?")), "Unrolled dice hidden");
            move(engine, 0, Action.ROLL, 0);
            List<Cell> dice = view(engine).cells();
            int first = Integer.parseInt(dice.get(0).symbol());
            int second = Integer.parseInt(dice.get(1).symbol());
            int third = Integer.parseInt(dice.get(2).symbol());
            observed.add(first + ":" + second + ":" + third);
            check(engine.outcome().prize().basePay(10) == 10L * SicboGame.multiplier(seed % 3, first, second, third, DEFAULTS), "Sicbo engine matches table");
        }
        check(observed.size() == 216, "Seeded engine exercises every dice result");
        throwsType(IllegalArgumentException.class, () -> ArcadeGames.create(Type.SICBO, 1, 0, DEFAULTS, 3));
    }

    private static void checkScratch() {
        Map<Integer, Integer> frequencies = new HashMap<>();
        for (int ticket = 0; ticket < 1000; ticket++) {
            frequencies.merge(ScratchGame.multiplierForTicket(ticket), 1, Integer::sum);
        }
        check(frequencies.equals(Map.of(0, 600, 1, 250, 2, 100, 5, 40, 20, 9, 100, 1)), "Exact scratch 1000-ticket weights");
        throwsType(IllegalArgumentException.class, () -> ScratchGame.multiplierForTicket(-1));
        throwsType(IllegalArgumentException.class, () -> ScratchGame.multiplierForTicket(1000));
        for (int seed = 0; seed < 1200; seed++) {
            ArcadeGame forward = game(Type.SCRATCH, 1, seed);
            ArcadeGame reverse = game(Type.SCRATCH, 1, seed);
            check(number(view(forward), "multiplier") == -1 && view(forward).scores().equals(List.of(0)), "Scratch prize hidden before completion");
            for (int index = 0; index < 9; index++) {
                move(forward, 0, Action.REVEAL, index);
                move(reverse, 0, Action.REVEAL, 8 - index);
                if (index == 0) {
                    frozen(forward, 0, view(forward).version(), Action.REVEAL, 0);
                }
            }
            check(forward.outcome().equals(reverse.outcome()), "Scratch purchase fixed before revealing");
            check(view(forward).cells().equals(view(reverse).cells()), "Scratch board independent of reveal order");
            int multiplier = number(view(forward), "multiplier");
            Map<String, Integer> counts = new HashMap<>();
            for (Cell cell : view(forward).cells()) {
                counts.merge(cell.symbol(), 1, Integer::sum);
            }
            check(multiplier == 0 ? counts.values().stream().noneMatch(count -> count >= 3)
                    : counts.getOrDefault("PRIZE_" + multiplier, 0) == 3, "Scratch visible nine symbols agree with prize");
            ArcadeGame timed = game(Type.SCRATCH, 1, seed);
            timed.timeout(0);
            check(timed.outcome().equals(forward.outcome()), "Scratch timeout pays fixed purchase");
            check(view(timed).cells().stream().allMatch(Cell::revealed), "Scratch timeout reveals every cell");
        }
    }

    private static List<Integer> safeCells(long seed, Rules rules) {
        ArcadeGame oracle = ArcadeGames.create(Type.MINES, 1, seed, rules, 0);
        oracle.timeout(0);
        List<Integer> indices = new ArrayList<>();
        for (Cell cell : view(oracle).cells()) {
            if (cell.symbol().equals("SAFE")) {
                indices.add(cell.index());
            }
        }
        return indices;
    }

    private static void checkMines() {
        check(MinesGame.combinations(25, 8).equals(BigInteger.valueOf(1081575)), "C25,8 exact");
        check(MinesGame.combinations(22, 8).equals(BigInteger.valueOf(319770)), "C22,8 exact");
        check(MinesGame.combinations(2, 3).equals(BigInteger.ZERO), "Impossible combination");
        for (int[] invalid : new int[][]{{-1, -2}, {-1, -1}, {-1, 0}, {0, -1}, {2, -1}, {Integer.MIN_VALUE, 0}}) {
            check(MinesGame.combinations(invalid[0], invalid[1]).equals(BigInteger.ZERO), "Negative combination parameter");
        }
        check(MinesGame.combinations(0, 0).equals(BigInteger.ONE), "Empty combination remains one");
        for (int count = 1; count <= 8; count++) {
            Prize prize = MinesGame.prizeFor(count, DEFAULTS);
            for (long bet : new long[] {0, 1, 7, 100, 999999999}) {
                BigInteger expected = BigInteger.valueOf(bet).multiply(BigInteger.valueOf(96))
                        .multiply(MinesGame.combinations(25, count))
                        .divide(BigInteger.valueOf(100).multiply(MinesGame.combinations(22, count)));
                check(prize.basePay(bet) == expected.longValueExact(), "Mines exact rational floor");
            }
        }
        boolean sawFirstMine = false;
        for (long seed = 0; seed < 128; seed++) {
            ArcadeGame engine = game(Type.MINES, 1, seed);
            check(view(engine).cells().stream().allMatch(cell -> cell.symbol().equals("?")), "Hidden mine layout");
            List<Integer> safe = safeCells(seed, DEFAULTS);
            check(safe.size() == 22, "Exactly three mines");
            frozen(engine, 0, 0, Action.CASH_OUT, 0);
            for (int count = 1; count <= 8; count++) {
                move(engine, 0, Action.REVEAL, safe.get(count - 1));
                if (count < 8) {
                    check(!view(engine).over(), "No premature mines cap");
                    frozen(engine, 0, view(engine).version(), Action.REVEAL, safe.get(count - 1));
                    check(view(engine).cells().stream().filter(Cell::revealed).count() == count, "Only selected mines cells revealed");
                }
            }
            check(view(engine).over() && number(view(engine), "safe") == 8, "Eighth safe reveal auto cashes");
            check(engine.outcome().prize().equals(MinesGame.prizeFor(8, DEFAULTS)), "Mines cap payout");
            ArcadeGame timed = game(Type.MINES, 1, seed);
            timed.timeout(0);
            check(view(timed).over() && !timed.outcome().prize().refund(), "First timeout settles, never refunds");
            if (!safe.contains(0)) {
                sawFirstMine = true;
                check(timed.outcome().prize().basePay(100) == 0, "First reveal may hit a mine");
            } else {
                check(timed.outcome().prize().equals(MinesGame.prizeFor(1, DEFAULTS)), "No-reveal timeout opens lowest safe cell and cashes");
            }
            ArcadeGame cash = game(Type.MINES, 1, seed);
            move(cash, 0, Action.REVEAL, safe.get(0));
            cash.timeout(view(cash).version());
            check(cash.outcome().prize().equals(MinesGame.prizeFor(1, DEFAULTS)), "Timeout banks existing safe reveals");
        }
        check(sawFirstMine, "Mines does not guarantee first-click safety");
    }

    private static void checkPressDice() {
        for (int seats = 2; seats <= 4; seats++) {
            ArcadeGame tied = game(Type.PRESSDICE, seats, 123);
            int[][] turns = new int[5][seats];
            while (!view(tied).over()) {
                Snapshot snapshot = view(tied);
                int played = 0;
                for (int count : turns[snapshot.round() - 1]) {
                    played += count;
                }
                check(snapshot.currentSeat() == (snapshot.round() - 1 + played) % seats, "Rotating round starter");
                turns[snapshot.round() - 1][snapshot.currentSeat()]++;
                move(tied, snapshot.currentSeat(), Action.BANK, 0);
            }
            for (int[] round : turns) {
                for (int count : round) {
                    check(count == 1, "Equal one turn per seat per round");
                }
            }
            check(tied.outcome().winners().size() == seats, "Pressdice zero-score shared tie");
            ArcadeGame timed = game(Type.PRESSDICE, seats, 4);
            for (int action = 0; !view(timed).over(); action++) {
                check(action < seats * 5, "Pressdice timeout bound");
                timed.timeout(view(timed).version());
            }
            check(timed.outcome().winners().size() == seats, "Timeout always banks, including zero");
            for (long seed = 0; seed < 80; seed++) {
                ArcadeGame rolling = game(Type.PRESSDICE, seats, seed);
                int actions = 0;
                while (!view(rolling).over()) {
                    Snapshot before = view(rolling);
                    move(rolling, before.currentSeat(), Action.ROLL, 0);
                    Snapshot after = view(rolling);
                    int die = number(after, "lastDie");
                    check(die >= 1 && die <= 6, "Valid d6");
                    if (die == 1) {
                        check(after.scores().get(before.currentSeat()).equals(before.scores().get(before.currentSeat())), "Rolling one loses only unbanked points");
                        check(after.turn() > before.turn(), "One always ends current turn");
                    } else if (number(before, "rolls") == 2) {
                        check(after.turn() > before.turn(), "Third non-one auto banks");
                    }
                    check(++actions <= seats * 5 * 3, "Pressdice maximum rolls finite");
                }
            }
        }
        for (long seed = 0; seed < 40; seed++) {
            ArcadeGame bankEarly = game(Type.PRESSDICE, 2, seed);
            ArcadeGame rollEarly = game(Type.PRESSDICE, 2, seed);
            move(bankEarly, 0, Action.BANK, 0);
            int initialRolls = 0;
            while (view(rollEarly).currentSeat() == 0) {
                move(rollEarly, 0, Action.ROLL, 0);
                check(++initialRolls <= 3, "Initial pressdice turn has a finite roll cap");
            }
            move(bankEarly, 1, Action.ROLL, 0);
            move(rollEarly, 1, Action.ROLL, 0);
            check(number(view(bankEarly), "lastDie") == number(view(rollEarly), "lastDie"), "Independent seat RNG streams");
        }
        ArcadeGame ai = game(Type.PRESSDICE, 2, 15);
        for (int action = 0; !view(ai).over(); action++) {
            Snapshot before = view(ai);
            int seat = before.currentSeat();
            check(ai.computerMove(seat, before.version()), "Pressdice AI legal");
            if (number(before, "turnScore") >= 8) {
                check(view(ai).turn() > before.turn(), "Pressdice AI banks at eight");
            }
            check(action < 60, "Pressdice AI bounded");
        }
    }

    private static void checkMemory() {
        Set<Integer> firstSeats = new HashSet<>();
        for (int seats = 2; seats <= 4; seats++) {
            for (long seed = 0; seed < 40; seed++) {
                ArcadeGame engine = game(Type.MEMORY, seats, seed);
                Snapshot start = view(engine);
                firstSeats.add(start.currentSeat());
                check(start.cells().size() == 16, "Shared sixteen-card deck");
                check(start.cells().stream().allMatch(cell -> cell.symbol().equals("?")), "Unseen memory cards hidden");
                int actor = start.currentSeat();
                move(engine, actor, Action.REVEAL, 0);
                check(number(view(engine), "attempts") == 0 && view(engine).currentSeat() == actor, "First flip stays in attempt");
                frozen(engine, actor, view(engine).version(), Action.REVEAL, 0);
                engine.timeout(view(engine).version());
                check(number(view(engine), "attempts") == 1, "Partial timeout consumes one attempt");
                check(view(engine).currentSeat() == (actor + 1) % seats, "Partial timeout passes turn");
                check(view(engine).cells().stream().noneMatch(Cell::revealed), "Partial timeout hides unmatched card");
                finishWithComputers(engine, 192);
                check(engine.outcome().scores().stream().mapToInt(Integer::intValue).sum() == 8, "Remembering AI finds all shared pairs");
            }
            ArcadeGame tied = game(Type.MEMORY, seats, 1);
            for (int attempt = 0; attempt < 48; attempt++) {
                check(!view(tied).over(), "Memory does not end before attempt cap on timeouts");
                tied.timeout(view(tied).version());
            }
            check(view(tied).over() && tied.outcome().winners().size() == seats, "Memory attempt cap and shared zero tie");
            check(number(view(tied), "attempts") == 48, "Exact memory attempt cap");
        }
        check(firstSeats.size() == 4, "Memory starter randomized across seats");
        // Revealing a complete public deck lets the checker choose pairs without inspecting private state.
        ArcadeGame known = game(Type.MEMORY, 2, 3);
        Map<String, List<Integer>> revealed = new HashMap<>();
        for (int index = 0; index < 16; index += 2) {
            int actor = view(known).currentSeat();
            move(known, actor, Action.REVEAL, index);
            move(known, actor, Action.REVEAL, index + 1);
            for (Cell cell : view(known).cells()) {
                if (cell.revealed()) {
                    List<Integer> indices = revealed.computeIfAbsent(cell.symbol(), ignored -> new ArrayList<>());
                    if (!indices.contains(cell.index())) {
                        indices.add(cell.index());
                    }
                }
            }
        }
        check(revealed.size() == 8 && revealed.values().stream().allMatch(pair -> pair.size() == 2), "Public deck consists of exactly eight pairs");
        for (List<Integer> pair : revealed.values()) {
            if (view(known).cells().get(pair.get(0)).matched()) {
                continue;
            }
            int actor = view(known).currentSeat();
            move(known, actor, Action.REVEAL, pair.get(0));
            move(known, actor, Action.REVEAL, pair.get(1));
            if (!view(known).over()) {
                check(view(known).currentSeat() != actor, "Matching also switches players");
            }
        }
        check(view(known).over() && known.outcome().scores().stream().mapToInt(Integer::intValue).sum() == 8, "All matched cards removed and scored once");
        // Before any public reveals, varying the hidden deck cannot change AI's first selected index.
        for (int seed = 0; seed < 30; seed++) {
            ArcadeGame engine = game(Type.MEMORY, 2, seed);
            check(engine.computerMove(view(engine).currentSeat(), 0), "Memory initial AI move");
            check(view(engine).cells().get(0).revealed(), "Memory AI explores first unseen index without peeking");
        }
    }

    private static void submitAll(ArcadeGame game, Action[] choices, boolean reverse) {
        int seats = choices.length;
        for (int index = 0; index < seats; index++) {
            int seat = reverse ? seats - 1 - index : index;
            if (!game.snapshot(seat).actions().isEmpty()) {
                move(game, seat, choices[seat], 0);
            }
        }
    }

    private static void checkVoyage() {
        for (int seats = 2; seats <= 4; seats++) {
            for (long seed = 0; seed < 120; seed++) {
                ArcadeGame forward = game(Type.VOYAGE, seats, seed);
                ArcadeGame reverse = game(Type.VOYAGE, seats, seed);
                for (int round = 1; !view(forward).over(); round++) {
                    check(round <= 8, "Voyage at most eight rounds");
                    Action[] choices = new Action[seats];
                    for (int seat = 0; seat < seats; seat++) {
                        choices[seat] = (round + seat) % 4 == 0 ? Action.SAFE : Action.RISK;
                    }
                    submitAll(forward, choices, false);
                    submitAll(reverse, choices, true);
                    check(view(forward).equals(view(reverse)), "Voyage submission-order independence");
                }
                check(forward.outcome().equals(reverse.outcome()), "Voyage order-independent ranking");
            }
            ArcadeGame safe = game(Type.VOYAGE, seats, 1);
            Action[] choices = new Action[seats];
            java.util.Arrays.fill(choices, Action.SAFE);
            for (int round = 1; round <= 8; round++) {
                submitAll(safe, choices, false);
            }
            check(view(safe).over() && safe.outcome().winners().size() == seats, "Voyage equal arrival shared tie");
            for (int seat = 0; seat < seats; seat++) {
                check(number(view(safe), "seat" + seat + "Progress") == 8, "Safe advances one segment");
                check(number(view(safe), "seat" + seat + "Locked") == 8, "Safe awards and locks one treasure per segment");
                check(number(view(safe), "seat" + seat + "Reached") == 1, "Arrival docks automatically");
            }
            ArcadeGame timed = game(Type.VOYAGE, seats, 2);
            timed.timeout(0);
            check(view(timed).over() && timed.outcome().winners().size() == seats, "Voyage all-pending timeout docks tied seats");
            ArcadeGame hiddenA = game(Type.VOYAGE, seats, 77);
            ArcadeGame hiddenB = game(Type.VOYAGE, seats, 77);
            move(hiddenA, 0, Action.RISK, 0);
            move(hiddenB, 0, Action.SAFE, 0);
            check(hiddenA.snapshot(1).equals(hiddenB.snapshot(1)), "Current simultaneous choices hidden from opponent");
            check(view(hiddenA).equals(view(hiddenB)), "Current simultaneous choices hidden from spectator");
            check(hiddenA.computerMove(1, 1) && hiddenB.computerMove(1, 1), "Voyage AI accepts pending seat");
            if (seats > 2) {
                check(view(hiddenA).equals(view(hiddenB)), "AI does not expose or react to unrevealed opponents");
            } else {
                check(number(view(hiddenA), "seat1LastAction") == number(view(hiddenB), "seat1LastAction"), "AI decision independent of opponent secret");
            }
            ArcadeGame pending = game(Type.VOYAGE, seats, 8);
            move(pending, 0, Action.SAFE, 0);
            frozen(pending, 0, 1, Action.RISK, 0);
            pending.timeout(1);
            check(number(view(pending), "seat0Progress") == 1 && number(view(pending), "seat0Active") == 1, "Timeout preserves existing hidden submissions");
            for (int seat = 1; seat < seats; seat++) {
                check(number(view(pending), "seat" + seat + "Active") == 0, "Timeout docks every unsubmitted seat");
            }
        }
        checkVoyageRiskAndRanking();
    }

    private static void checkVoyageRiskAndRanking() {
        boolean sawBust = false;
        boolean sawSuccess = false;
        for (long seed = 0; seed < 80; seed++) {
            ArcadeGame engine = game(Type.VOYAGE, 2, seed);
            submitAll(engine, new Action[] {Action.SAFE, Action.SAFE}, false);
            submitAll(engine, new Action[] {Action.RISK, Action.DOCK}, false);
            int die = number(view(engine), "seat0LastDie");
            if (die == 1) {
                sawBust = true;
                check(number(view(engine), "seat0Progress") == 0 && view(engine).scores().get(0) == 0, "Risk one retreats and clears all unbanked treasure");
            } else {
                sawSuccess = true;
                check(number(view(engine), "seat0Progress") == 3 && view(engine).scores().get(0) == 4, "Risk success adds two progress and three treasure");
            }
            check(number(view(engine), "seat1Locked") == 1, "Dock locks existing treasure");
            finishWithComputers(engine, 16);
        }
        check(sawBust && sawSuccess, "Voyage exercises risk success and failure");
        Rules rules = new Rules(5, 48, 8, 3, 8, 96, 3, 8, 2, 2, 30);
        ArcadeGame ranking = ArcadeGames.create(Type.VOYAGE, 2, 1, rules, 0);
        submitAll(ranking, new Action[] {Action.SAFE, Action.SAFE}, false);
        submitAll(ranking, new Action[] {Action.SAFE, Action.DOCK}, false);
        check(ranking.outcome().winners().equals(List.of(0)), "Arriving at destination outranks docked vessel");
        ArcadeGame treasures = game(Type.VOYAGE, 3, 5);
        submitAll(treasures, new Action[] {Action.SAFE, Action.DOCK, Action.SAFE}, false);
        submitAll(treasures, new Action[] {Action.DOCK, Action.DOCK, Action.DOCK}, false);
        check(treasures.outcome().winners().equals(List.of(0, 2)), "Higher banked treasure wins and tied leaders share");
        boolean arrivalPriority = false;
        boolean progressTieBreak = false;
        for (long seed = 0; seed < 80; seed++) {
            ArcadeGame one = game(Type.VOYAGE, 2, seed);
            ArcadeGame two = game(Type.VOYAGE, 2, seed);
            submitAll(one, new Action[] {Action.SAFE, Action.RISK}, false);
            submitAll(two, new Action[] {Action.RISK, Action.RISK}, false);
            check(number(view(one), "seat1LastDie") == number(view(two), "seat1LastDie"), "Voyage independent random stream for each seat");
            ArcadeGame arrival = game(Type.VOYAGE, 2, seed);
            boolean threeSuccesses = true;
            for (int round = 1; round <= 8; round++) {
                submitAll(arrival, new Action[] {Action.SAFE, round <= 3 ? Action.RISK : Action.DOCK}, false);
                if (round <= 3) {
                    threeSuccesses &= number(view(arrival), "seat1LastDie") > 1;
                }
            }
            if (threeSuccesses) {
                arrivalPriority = true;
                check(arrival.outcome().scores().equals(List.of(8, 9)), "Arrival ranking fixture has less treasure at finish");
                check(arrival.outcome().winners().equals(List.of(0)), "Arrival priority beats strictly higher treasure");
            }
            ArcadeGame distance = game(Type.VOYAGE, 2, seed);
            submitAll(distance, new Action[] {Action.RISK, Action.SAFE}, false);
            boolean success = number(view(distance), "seat0LastDie") > 1;
            submitAll(distance, new Action[] {Action.DOCK, Action.SAFE}, false);
            submitAll(distance, new Action[] {Action.DOCK, Action.SAFE}, false);
            submitAll(distance, new Action[] {Action.DOCK, Action.DOCK}, false);
            if (success) {
                progressTieBreak = true;
                check(distance.outcome().scores().equals(List.of(3, 3)), "Progress tie-break fixture has equal treasure");
                check(distance.outcome().winners().equals(List.of(1)), "Equal treasure ranks by greater progress");
            }
        }
        check(arrivalPriority && progressTieBreak, "All voyage ranking tiers exercised");
    }

    private static void checkInvalidAndImmutable() {
        for (Type type : Type.values()) {
            int seats = type.competitive() ? 3 : 1;
            ArcadeGame engine = game(type, seats, 45);
            Snapshot before = view(engine);
            check(before.actions().isEmpty(), "Spectators have no actions");
            int actor = before.currentSeat() < 0 ? 0 : before.currentSeat();
            Action legal = engine.snapshot(actor).actions().iterator().next();
            frozen(engine, -1, before.version(), legal, 0);
            frozen(engine, seats, before.version(), legal, 0);
            frozen(engine, actor, before.version() + 1, legal, 0);
            frozen(engine, actor, before.version(), null, 0);
            frozen(engine, actor, before.version(), legal, Integer.MAX_VALUE);
            if (seats > 1 && type != Type.VOYAGE) {
                frozen(engine, (actor + 1) % seats, before.version(), legal, 0);
            }
            engine.timeout(before.version() + 1);
            check(before.equals(view(engine)), "Stale timeout ignored");
            check(!engine.computerMove(actor, before.version() + 1), "Stale AI ignored");
            check(before.equals(view(engine)), "Stale AI immutable");
            check(!engine.computerMove(-1, before.version()), "Spectator cannot AI move");
            throwsType(IllegalArgumentException.class, () -> engine.snapshot(-2));
            throwsType(IllegalArgumentException.class, () -> engine.snapshot(seats));
            throwsType(UnsupportedOperationException.class, () -> before.scores().add(1));
            throwsType(UnsupportedOperationException.class, () -> before.cells().add(new Cell(99, "test", false, false)));
            throwsType(UnsupportedOperationException.class, () -> before.actions().add(Action.ROLL));
            throwsType(UnsupportedOperationException.class, () -> before.numbers().put("test", 1L));
            throwsType(UnsupportedOperationException.class, () -> before.pendingSeats().add(99));
            check(engine.computerMove(actor, before.version()), "Initial AI legal");
            Snapshot changed = view(engine);
            check(changed.version() == before.version() + 1, "Exactly one version per accepted mutation");
            frozen(engine, actor, before.version(), legal, 0);
            finishWithComputers(engine, 300);
            Outcome outcome = engine.outcome();
            throwsType(UnsupportedOperationException.class, () -> outcome.winners().add(99));
            throwsType(UnsupportedOperationException.class, () -> outcome.scores().add(99));
            for (int seat = 0; seat < seats; seat++) {
                check(engine.snapshot(seat).actions().isEmpty(), "Completed players have no legal actions");
            }
            check(before.version() == 0 && before.scores().stream().allMatch(score -> score == 0), "Old snapshots remain unchanged");
        }
    }

    private static void checkConfiguredRules() {
        Rules configured = new Rules(2, 8, 3, 10, 15, 75, 1, 12, 16, 7, 99);
        ArcadeGame mines = ArcadeGames.create(Type.MINES, 1, 7, configured, 0);
        List<Integer> safe = safeCells(7, configured);
        check(safe.size() == 15, "Configured mine count");
        for (int index : safe) {
            move(mines, 0, Action.REVEAL, index);
        }
        check(view(mines).over() && number(view(mines), "safe") == 15, "Configured mine cap");
        check(mines.outcome().prize().equals(MinesGame.prizeFor(15, configured)), "Configured mine return percent");
        ArcadeGame press = ArcadeGames.create(Type.PRESSDICE, 4, 1, configured, 0);
        int actions = 0;
        while (!view(press).over()) {
            move(press, view(press).currentSeat(), Action.ROLL, 0);
            check(++actions <= 8, "Configured pressdice finite turn budget");
        }
        check(actions == 8 && view(press).round() == 2, "Configured press round and roll caps");
        ArcadeGame memory = ArcadeGames.create(Type.MEMORY, 2, 1, configured, 0);
        check(view(memory).cells().size() == 24, "Configured memory pair count");
        for (int attempt = 0; attempt < 8; attempt++) {
            memory.timeout(view(memory).version());
        }
        check(view(memory).over(), "Configured memory attempt cap");
        ArcadeGame voyage = ArcadeGames.create(Type.VOYAGE, 2, 1, configured, 0);
        for (int round = 0; round < 3; round++) {
            submitAll(voyage, new Action[] {Action.SAFE, Action.SAFE}, false);
        }
        check(view(voyage).over() && number(view(voyage), "seat0Progress") == 3
                && number(view(voyage), "seat0Reached") == 0, "Configured voyage length and round cap");
        check(SicboGame.multiplier(0, 1, 2, 3, configured) == 7, "Configured normal Sicbo multiplier");
        check(SicboGame.multiplier(2, 4, 4, 4, configured) == 99, "Configured triple Sicbo multiplier");
        Rules high = new Rules(10, 96, 8, 1, 24, 100, 6, 4, 2, 100, 1000);
        for (Type type : Type.values()) {
            ArcadeGame engine = ArcadeGames.create(type, type.competitive() ? 4 : 1, Long.MIN_VALUE, high, 0);
            finishWithComputers(engine, 600);
        }
    }

    private static void checkFiniteSeeds() {
        long[] seeds = {Long.MIN_VALUE, Long.MAX_VALUE, -1, 0, 1, 2, 42, 0x5555555555555555L, 0xAAAAAAAAAAAAAAAAL};
        for (Type type : Type.values()) {
            for (long seed : seeds) {
                int minimumSeats = type.competitive() ? 2 : 1;
                int maximumSeats = type.competitive() ? 4 : 1;
                for (int seats = minimumSeats; seats <= maximumSeats; seats++) {
                    ArcadeGame first = game(type, seats, seed);
                    ArcadeGame second = game(type, seats, seed);
                    check(view(first).equals(view(second)), "Equal seed initial snapshot");
                    finishWithComputers(first, 600);
                    finishWithComputers(second, 600);
                    check(view(first).equals(view(second)) && first.outcome().equals(second.outcome()), "Equal seed deterministic replay");
                    ArcadeGame timed = game(type, seats, seed);
                    int steps = 0;
                    while (!view(timed).over()) {
                        timed.timeout(view(timed).version());
                        check(++steps <= 96, "Extreme-seed timeout game is finite");
                    }
                    check(timed.outcome() != null && !timed.outcome().prize().refund(), "Timeout cannot mint refund");
                }
            }
        }
    }
}
