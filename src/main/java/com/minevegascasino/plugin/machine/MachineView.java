package com.minevegascasino.plugin.machine;

/** Implemented by inventory holders bound to one captured machine epoch. */
public interface MachineView {
   MachineRef machineRef();

   default Machine machine() { return machineRef().machine(); }
}
