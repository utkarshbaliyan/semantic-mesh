package org.semanticmesh;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Epidemic store-and-forward: every frame is offered once to every connected peer, except where it came
 *  from and its originator. A frame whose destination is directly connected goes only to that destination. */
final class RelayRouter {
    enum Outcome { DUPLICATE, FOR_ME, CARRIED }
    interface Sender { void send(byte[] data, String peer); }
    interface KeyLookup { PeerKeys keysFor(String id); }

    final String local;
    final RelayStore store;
    Sender sender = (d, p) -> {};
    KeyLookup keys = id -> null;
    private Set<String> peers = new HashSet<>();
    private final Map<String, Set<String>> offered = new HashMap<>();

    RelayRouter(String local, RelayStore store) { this.local = local; this.store = store; }

    synchronized void setPeers(Set<String> next, long now) {
        for (String gone : new HashSet<>(peers)) if (!next.contains(gone)) for (Set<String> s : offered.values()) s.remove(gone);
        peers = new HashSet<>(next); flush(now);
    }
    synchronized void originate(SealedFrame frame, long now) throws Exception {
        if (!frame.from.equals(local)) throw new Exception("Invalid relayed message.");
        if (store.insert(frame, local, now)) flush(now);
    }
    synchronized Outcome accept(SealedFrame frame, String peer, long now) throws Exception {
        frame.validate(now);
        PeerKeys k = keys.keysFor(frame.from);
        if (k != null && !frame.verify(k)) throw new Exception("Relayed message failed verification and was dropped.");
        if (frame.from.equals(local) || !store.insert(frame, local, now)) return Outcome.DUPLICATE;
        offered.computeIfAbsent(frame.id, x -> new HashSet<>()).add(peer);
        if (frame.to.equals(local)) return Outcome.FOR_ME;
        flush(now); return Outcome.CARRIED;
    }
    synchronized int carriedCount(long now) {
        int n = 0; for (SealedFrame f : store.active(now)) if (!f.from.equals(local) && !f.to.equals(local)) n++; return n;
    }
    synchronized RelayDigest digest(long now) {
        Set<String> ids = new HashSet<>(); for (SealedFrame f : store.active(now)) ids.add(f.id);
        return RelayDigest.of(ids);
    }
    synchronized void markKnown(RelayDigest digest, String peer, long now) {
        for (SealedFrame f : store.active(now)) if (digest.contains(f.id)) offered.computeIfAbsent(f.id, x -> new HashSet<>()).add(peer);
    }
    synchronized void flush(long now) {
        List<SealedFrame> live = store.active(now);
        Set<String> liveIds = new HashSet<>(); for (SealedFrame f : live) liveIds.add(f.id);
        offered.keySet().retainAll(liveIds);
        for (SealedFrame frame : live) {
            if (frame.to.equals(local) || frame.hops >= 8) continue;
            List<String> targets = new ArrayList<>();
            if (peers.contains(frame.to)) targets.add(frame.to);
            else for (String p : peers) if (!p.equals(frame.from)) targets.add(p);
            Collections.sort(targets);
            Set<String> done = offered.computeIfAbsent(frame.id, x -> new HashSet<>());
            for (String peer : targets) {
                if (done.contains(peer)) continue;
                try { byte[] data = frame.forwarded().encoded(); done.add(peer); sender.send(data, peer); } catch (Exception ignored) {}
            }
        }
    }
}
