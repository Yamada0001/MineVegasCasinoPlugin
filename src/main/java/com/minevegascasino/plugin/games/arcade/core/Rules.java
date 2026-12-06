package com.minevegascasino.plugin.games.arcade.core;

/** Bounded knobs; all randomness, currency and scheduling stay outside configuration. */
public record Rules(int pressDiceRounds, int memoryAttemptLimit, int voyageRounds,
                    int minesCount, int minesMaxReveals, int minesReturnPercent,
                    int pressDiceMaxRolls, int memoryPairs, int voyageLength,
                    int sicboNormalPay, int sicboTriplePay) {
    public Rules {
        bounded("pressDiceRounds", pressDiceRounds, 1, 10);
        bounded("memoryAttemptLimit", memoryAttemptLimit, 8, 96);
        bounded("voyageRounds", voyageRounds, 1, 8);
        bounded("minesCount", minesCount, 1, 10);
        bounded("minesMaxReveals", minesMaxReveals, 1, 25 - minesCount);
        bounded("minesReturnPercent", minesReturnPercent, 1, 100);
        bounded("pressDiceMaxRolls", pressDiceMaxRolls, 1, 6);
        bounded("memoryPairs", memoryPairs, 4, 12);
        bounded("voyageLength", voyageLength, 2, 16);
        bounded("sicboNormalPay", sicboNormalPay, 1, 100);
        bounded("sicboTriplePay", sicboTriplePay, 1, 1000);
    }

    public Rules(int pressDiceRounds, int memoryAttemptLimit, int voyageRounds) {
        this(pressDiceRounds, memoryAttemptLimit, voyageRounds, 3, 8, 96, 3, 8, 8, 2, 30);
    }

    public static Rules defaults() {
        return new Rules(5, 48, 8);
    }

    private static void bounded(String name, int value, int minimum, int maximum) {
        if (value < minimum || value > maximum) {
            throw new IllegalArgumentException(name + " must be " + minimum + ".." + maximum);
        }
    }
}
