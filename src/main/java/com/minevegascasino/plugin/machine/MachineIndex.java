package com.minevegascasino.plugin.machine;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Only anchor chunks within one chunk of the event can own a cell or need repair. */
final class MachineIndex {
    private record Chunk(String world, int x, int z) {}
    private final Map<Chunk, Set<Machine>> nearby = new ConcurrentHashMap<>();

    // Writers are serialized with registry changes. Readers never lock a machine or access Bukkit.
    synchronized void update(Machine machine, boolean add) {
        int cx = machine.bx >> 4, cz = machine.bz >> 4;
        for (int x = cx - 1; x <= cx + 1; x++) {
            for (int z = cz - 1; z <= cz + 1; z++) {
                Chunk key = new Chunk(machine.worldName, x, z);
                if (add) {
                    nearby.computeIfAbsent(key, ignored -> ConcurrentHashMap.newKeySet()).add(machine);
                } else {
                    Set<Machine> bucket = nearby.get(key);
                    if (bucket != null && bucket.remove(machine) && bucket.isEmpty()) nearby.remove(key);
                }
            }
        }
    }

    Set<Machine> near(String world, int x, int z) {
        return nearby.getOrDefault(new Chunk(world, x, z), Set.of());
    }

    Machine at(String world, int x, int y, int z) {
        for (Machine machine : near(world, x >> 4, z >> 4)) {
            if (!machine.retired() && machine.bx == x && machine.by == y && machine.bz == z) return machine;
        }
        return null;
    }

    Machine owner(String world, int x, int y, int z) {
        for (Machine machine : near(world, x >> 4, z >> 4)) {
            if (!machine.retired() && machine.bounds.contains(x, y, z)) return machine;
        }
        return null;
    }

    /** Inclusive bounds of logical model cells, not every decorative vertex or the click hitbox. */
    record Bounds(int x0, int x1, int y0, int y1, int z0, int z1) {
        static Bounds of(Machine machine) {
            Machine.Kind kind = machine.kind;
            boolean vertical = kind == Machine.Kind.SLOT || kind == Machine.Kind.WHEEL || kind == Machine.Kind.PLINKO;
            int left = -kind.anchorColumn(), right = left + kind.columns() - 1;
            int front = vertical ? 0 : -kind.anchorRow(), back = vertical ? 0 : front + kind.rows() - 1;
            // Rig.facing rotates a quarter turn as (x, z) -> (-z, x).
            for (int turns = Rig.turns(machine.yaw); turns > 0; turns--) {
                int nextLeft = -back, nextRight = -front;
                front = left; back = right;
                left = nextLeft; right = nextRight;
            }
            return new Bounds(machine.bx + left, machine.bx + right, machine.by,
                machine.by + (vertical ? kind.rows() - 1 : 1), machine.bz + front, machine.bz + back);
        }

        boolean contains(int x, int y, int z) {
            return x >= x0 && x <= x1 && y >= y0 && y <= y1 && z >= z0 && z <= z1;
        }

        boolean touches(int x, int z) {
            return x >= (x0 >> 4) && x <= (x1 >> 4) && z >= (z0 >> 4) && z <= (z1 >> 4);
        }

        List<int[]> chunks() {
            List<int[]> result = new java.util.ArrayList<>(4);
            for (int x = x0 >> 4; x <= (x1 >> 4); x++) {
                for (int z = z0 >> 4; z <= (z1 >> 4); z++) result.add(new int[]{x, z});
            }
            return result;
        }
    }
}
