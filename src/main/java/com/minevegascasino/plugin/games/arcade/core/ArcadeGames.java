package com.minevegascasino.plugin.games.arcade.core;

import java.util.Objects;

/** Factory for independent deterministic engines. */
public final class ArcadeGames {
    private ArcadeGames() { }

    public static ArcadeGame create(ArcadeGame.Type type, int seats, long seed,
                                    Rules rules, int selection) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(rules, "rules");
        if (type.competitive() ? seats < 2 || seats > 4 : seats != 1) {
            throw new IllegalArgumentException("Solo games need 1 seat; competitive games need 2..4");
        }
        return switch (type) {
            case SICBO -> new SicboGame(seed, rules, selection);
            case MINES -> new MinesGame(seed, rules);
            case SCRATCH -> new ScratchGame(seed);
            case PRESSDICE -> new PressDiceGame(seats, seed, rules);
            case MEMORY -> new MemoryGame(seats, seed, rules);
            case VOYAGE -> new VoyageGame(seats, seed, rules);
        };
    }
}
