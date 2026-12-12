package com.minevegascasino.plugin.machine;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.joml.Vector3f;

/** The oracle enumerates actual rendered tiles rather than using the index's bounding-box math. */
public final class MachineIndexProperties {
    private record Cell(int x, int y, int z) {}
    private record Chunk(int x, int z) {}
    private static volatile long sink;

    public static void main(String[] args) {
        int layouts = 0;
        for (Machine.Kind kind : Machine.Kind.values()) for (int turns = 0; turns < 4; turns++) {
            for (int x = -16; x < 0; x++) for (int z = 0; z < 16; z++) {
                Machine m = new Machine(kind, "test", "world", x, -9, z, turns * 90);
                verify(m, turns);
                layouts++;
            }
        }
        overlap();
        System.out.println("MachineIndexProperties: " + layouts + " layouts, all chunk residues, overlap and removal passed");
        if (args.length > 0 && args[0].equals("benchmark")) {
            for (int count : new int[]{16, 256, 2048}) benchmark(count);
        }
    }

    private static void verify(Machine m, int turns) {
        Set<Cell> cells = new HashSet<>();
        Set<Chunk> chunks = new HashSet<>();
        for (int tile = 0; tile < m.kind.partCount(); tile++) {
            Vector3f local = switch (m.kind) {
                case WHEEL -> Rig.wheelCell(tile);
                case PLINKO -> Rig.plinkoCell(tile);
                case SLOT -> new Vector3f(0, tile, 0);
                case BLACKJACK -> Rig.blackjackCell(tile);
                case POKER -> Rig.pokerCell(tile);
                case DERBY -> Rig.derbyCell(tile);
                case ROULETTE -> Rig.rouletteCell(tile);
                default -> {
                    var point = ArcadeRig.bodyTranslation(0, tile);
                    yield new Vector3f((float) point.x(), 0, (float) point.z());
                }
            };
            var pos = Rig.facing(turns).transform(local);
            int x = m.bx + Math.round(pos.x), z = m.bz + Math.round(pos.z);
            chunks.add(new Chunk(Math.floorDiv(x, 16), Math.floorDiv(z, 16)));
            cells.add(new Cell(x, m.by + Math.round(pos.y), z));
            cells.add(new Cell(x, m.by + 1, z));
        }
        MachineIndex index = new MachineIndex();
        index.update(m, true);
        Set<Chunk> actual = new HashSet<>();
        for (int[] c : MachineManager.occupiedChunks(m)) {
            if (!actual.add(new Chunk(c[0], c[1])) || !m.bounds.touches(c[0], c[1])) fail(m, "chunk duplication");
        }
        if (!actual.equals(chunks)) fail(m, "ticket coverage " + chunks + " != " + actual);
        for (int x = m.bx - 4; x <= m.bx + 4; x++) for (int z = m.bz - 4; z <= m.bz + 4; z++) {
            for (int y = m.by - 1; y <= m.by + 3; y++) {
                boolean expected = cells.contains(new Cell(x, y, z));
                if ((index.owner("world", x, y, z) == m) != expected) fail(m, "owner at " + new Cell(x, y, z));
            }
        }
        if (index.at("world", m.bx, m.by, m.bz) != m || index.owner("nether", m.bx, m.by, m.bz) != null) fail(m, "world or anchor");
        for (int x = -3; x <= 1; x++) for (int z = -2; z <= 2; z++) {
            boolean expected = Math.abs(x + 1) <= 1 && Math.abs(z) <= 1;
            if (index.near("world", x, z).contains(m) != expected) fail(m, "near");
        }
        index.update(m, false);
        for (int x = -2; x <= 0; x++) for (int z = -1; z <= 1; z++) {
            if (!index.near("world", x, z).isEmpty()) fail(m, "leaked bucket");
        }
    }

    private static void overlap() {
        MachineIndex index = new MachineIndex();
        Machine a = new Machine(Machine.Kind.POKER, "a", "world", 0, 5, 0, 0);
        Machine b = new Machine(Machine.Kind.ROULETTE, "b", "world", 1, 5, 0, 0);
        index.update(a, true); index.update(b, true);
        a.retire();
        if (index.owner("world", 1, 5, 0) != b) fail(a, "retired owner");
        index.update(a, false); index.update(a, false);
        b.name = "renamed";
        if (index.owner("world", 1, 5, 0) != b) fail(b, "lost survivor");
        index.update(b, false);
        if (index.owner("world", 1, 5, 0) != null) fail(b, "stale owner");
    }

    private static void fail(Machine m, String why) {
        throw new AssertionError(m.kind + " yaw=" + m.yaw + " anchor=" + m.bx + "," + m.bz + ": " + why);
    }

    private static void benchmark(int count) {
        var index = new MachineIndex();
        var registry = new ConcurrentHashMap<String, Machine>();
        for (int i = 0; i < count; i++) {
            Machine m = new Machine(Machine.Kind.SICBO, "m" + i, "world", i * 48, 64, 0, 0);
            registry.put(m.name, m); index.update(m, true);
        }
        int queries = Math.max(4096, 262144 / count);
        long[] scan = new long[7], lookup = new long[7];
        for (int round = -3; round < 7; round++) {
            for (int pass = 0; pass < 2; pass++) {
                boolean fast = ((round + pass) & 1) == 0;
                long start = System.nanoTime(), hits = 0;
                for (int i = 0; i < queries; i++) {
                    int x = (i * 71 % count) * 48 + ((i & 1) == 0 ? 1 : 9);
                    if (fast) {
                        if (index.owner("world", x, 64, 0) != null) hits++;
                    } else {
                        for (Machine m : registry.values()) {
                            if (m.worldName.equals("world") && m.bounds.contains(x, 64, 0)) { hits++; break; }
                        }
                    }
                }
                long elapsed = System.nanoTime() - start;
                sink = hits;
                if (hits != queries / 2) throw new AssertionError("benchmark mismatch");
                if (round >= 0) (fast ? lookup : scan)[round] = elapsed;
            }
        }
        Arrays.sort(scan); Arrays.sort(lookup);
        System.out.printf(Locale.ROOT, "n=%d scan=%.1f ns/op indexed=%.1f ns/op median ratio=%.2fx%n",
            count, (double) scan[3] / queries, (double) lookup[3] / queries, (double) scan[3] / lookup[3]);
    }
}
