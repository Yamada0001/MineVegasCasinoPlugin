package com.minevegascasino.plugin.machine;

import java.util.Objects;
import java.util.UUID;

/** A captured runtime epoch: names are deliberately not identities. */
public record MachineRef(Machine machine, UUID token) {
   public MachineRef {
      Objects.requireNonNull(machine, "machine");
      Objects.requireNonNull(token, "token");
   }

   public static MachineRef capture(Machine machine) {
      return new MachineRef(machine, machine.token());
   }

   public boolean isCurrent(MachineManager manager) {
      return token.equals(machine.token()) && manager.isCurrent(machine);
   }
}
