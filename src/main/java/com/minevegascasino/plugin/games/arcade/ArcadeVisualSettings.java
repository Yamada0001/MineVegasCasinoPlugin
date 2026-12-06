package com.minevegascasino.plugin.games.arcade;

/** Independent, server-controlled visual options for the six arcade games. */
public record ArcadeVisualSettings(boolean models, boolean guiIcons, boolean animations, int resultDisplayTicks) {
    public ArcadeVisualSettings {
        if (resultDisplayTicks < 0 || resultDisplayTicks > 200) {
            throw new IllegalArgumentException("Arcade result display ticks must be between 0 and 200");
        }
    }

    public static ArcadeVisualSettings defaults() {
        return new ArcadeVisualSettings(true, true, true, 40);
    }
}
