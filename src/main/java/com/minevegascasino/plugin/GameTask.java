package com.minevegascasino.plugin;

import java.util.UUID;

public interface GameTask {
   UUID playerId();

   void abort();
}
