package org.semanticmesh;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import java.io.File;
import java.util.*;
import static org.junit.Assert.*;

/** Verifies MeshNode's relay wiring: a message to a key-pinned contact who is not directly connected is
 *  sealed into a frame, carried over the mesh, opened by the recipient, and acknowledged back. */
public class MeshRelayTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();

    private static final class MemoryStore implements Store {
        final List<Envelope> entries = new ArrayList<>();
        public boolean put(Envelope e) throws Exception {
            if (e.expired()) return false;
            for (Envelope x : entries) if (x.id().equals(e.id())) return false;
            entries.add(e); return true;
        }
        public List<Envelope> active() throws Exception {
            List<Envelope> live = new ArrayList<>();
            for (Envelope e : entries) if (!e.expired()) live.add(e);
            return live;
        }
    }
    private final Map<String, MeshNode> net = new HashMap<>();

    private MeshNode relayNode(String name) throws Exception {
        String id = UUID.randomUUID().toString();
        File dir = temp.newFolder(name);
        NodeKeys keys = new NodeKeys(new File(dir, "node-keys.json"));
        RelayRouter router = new RelayRouter(id, new RelayStore(new File(dir, "relay.json")));
        MeshNode.Links links = new MeshNode.Links() {
            public void send(byte[] frame, String peer) { MeshNode o = net.get(peer); if (o != null) o.receive(frame, id); }
            public boolean connected(String peer) { return false; } // never a direct chat link; only the mesh
            public void sendFile(File file, String n, String peer) {}
            public void cancelFiles() {}
        };
        MeshNode.Events events = new MeshNode.Events() { public void changed() {} public void status(String t) {} };
        MeshNode node = new MeshNode(id, new MemoryStore(), new ContactBook(new File(dir, "contacts.json"), name),
            new GroupBook(new File(dir, "groups.json")), new MediaVault(new File(dir, "media")), links, events, keys, router);
        net.put(id, node);
        return node;
    }
    /** Mutual contacts with each other's keys pinned (as a QR add or a first direct meeting would do). */
    private static void befriendWithKeys(MeshNode a, MeshNode b) throws Exception {
        a.contacts.accept(b.me()); a.contacts.pin(b.publicKeys(), b.identity);
        b.contacts.accept(a.me()); b.contacts.pin(a.publicKeys(), a.identity);
    }

    @Test public void messageIsSealedCarriedOpenedAndAcknowledged() throws Exception {
        MeshNode alice = relayNode("alice"), bob = relayNode("bob");
        befriendWithKeys(alice, bob);
        // Each can forward frames toward the other through the mesh, though not directly connected.
        alice.setConnectedPeers(new HashSet<>(List.of(bob.identity)));
        bob.setConnectedPeers(new HashSet<>(List.of(alice.identity)));
        assertTrue(alice.reachableViaMesh(bob.identity));

        alice.sendText("through the mesh", bob.identity, null);
        List<Envelope> got = bob.conversation(alice.identity, null);
        assertEquals(1, got.size());
        assertEquals("through the mesh", got.get(0).text());
        // The receipt travels back as its own sealed frame.
        Envelope sent = alice.conversation(bob.identity, null).get(0);
        assertEquals("Delivered to app", alice.deliveryStatus(sent, alice.receipts()));
    }

    @Test public void frameFromUnpinnedSenderIsNotDelivered() throws Exception {
        MeshNode alice = relayNode("alice"), bob = relayNode("bob");
        // Bob knows alice as a contact but has NOT pinned her keys -> cannot open a relayed frame from her.
        alice.contacts.accept(bob.me()); alice.contacts.pin(bob.publicKeys(), bob.identity);
        bob.contacts.accept(alice.me());
        alice.setConnectedPeers(new HashSet<>(List.of(bob.identity)));
        alice.sendText("no keys yet", bob.identity, null);
        assertTrue(bob.conversation(alice.identity, null).isEmpty());
    }
}
