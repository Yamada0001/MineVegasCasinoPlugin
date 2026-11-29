package com.minevegascasino.plugin.games.shared;

import java.util.UUID;

public interface GameTask {
   UUID playerId();

   void abort();
}
