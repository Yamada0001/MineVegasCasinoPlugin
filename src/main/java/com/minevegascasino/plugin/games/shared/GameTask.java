package com.minevegascasino.plugin.games.shared;

import java.util.UUID;

public interface GameTask {
   com.minevegascasino.plugin.machine.Machine machine();

   UUID playerId();

   default java.util.Set<UUID> participantIds() {
      UUID id = playerId();
      return id == null ? java.util.Set.of() : java.util.Set.of(id);
   }

   void abort();
}
