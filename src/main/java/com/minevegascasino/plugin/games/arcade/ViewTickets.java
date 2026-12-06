package com.minevegascasino.plugin.games.arcade;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/** Keeps explicit open intent when a newer automatic snapshot replaces its queued render. */
public final class ViewTickets {
    private record Key(UUID viewer, UUID table) {}
    public record Ticket(UUID viewer, UUID table, long sequence) {}
    private final AtomicLong sequence = new AtomicLong();
    private final Map<Key, Long> latest = new ConcurrentHashMap<>();
    private final Map<UUID, Ticket> requested = new ConcurrentHashMap<>();

    public Ticket issue(UUID viewer, UUID table, boolean explicit) {
        Ticket ticket = new Ticket(viewer, table, this.sequence.incrementAndGet());
        this.latest.put(new Key(viewer, table), ticket.sequence());
        if (explicit) this.requested.put(viewer, ticket);
        return ticket;
    }

    public boolean current(Ticket ticket) {
        return Long.valueOf(ticket.sequence()).equals(this.latest.get(new Key(ticket.viewer(), ticket.table())));
    }

    public boolean requested(Ticket ticket) {
        Ticket request = this.requested.get(ticket.viewer());
        return request != null && request.table().equals(ticket.table()) && request.sequence() <= ticket.sequence();
    }

    public void rendered(Ticket ticket) {
        this.requested.computeIfPresent(ticket.viewer(), (viewer, request) -> request.table().equals(ticket.table())
            && request.sequence() <= ticket.sequence() ? null : request);
    }

    public void forgetViewer(UUID viewer) {
        this.requested.remove(viewer);
        this.latest.keySet().removeIf(key -> key.viewer().equals(viewer));
    }

    public void forgetTable(UUID table) {
        this.requested.entrySet().removeIf(entry -> entry.getValue().table().equals(table));
        this.latest.keySet().removeIf(key -> key.table().equals(table));
    }
}
