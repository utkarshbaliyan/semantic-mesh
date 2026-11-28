package org.semanticmesh;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import static org.junit.Assert.*;

public class RelayTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    private final long now = System.currentTimeMillis();
    private NodeKeys keys(String n) throws Exception { return new NodeKeys(new File(temp.newFolder(n), "k.json")); }
    private RelayStore store(String n) throws Exception { return new RelayStore(new File(temp.newFolder("s" + n), "relay.json")); }
    private String id() { return UUID.randomUUID().toString().toLowerCase(); }

    @Test public void sealedFrameRoundTripAndTamperRejected() throws Exception {
        String a = id(), b = id();
        NodeKeys ak = keys("a"), bk = keys("b");
        Envelope e = Envelope.message(a, "secret body", b, null);
        SealedFrame frame = SealedFrame.seal(e, ak, bk.publicKeys);
        assertEquals("secret body", frame.open(bk, b, ak.publicKeys, now).text());
        // Tampered ciphertext fails to open.
        org.json.JSONObject bad = new org.json.JSONObject(frame.json.toString());
        byte[] boxBytes = java.util.Base64.getDecoder().decode(frame.box); boxBytes[20] ^= 1;
        bad.put("box", java.util.Base64.getEncoder().encodeToString(boxBytes));
        try { new SealedFrame(bad).open(bk, b, ak.publicKeys, now); fail("tampered frame opened"); } catch (Exception expected) {}
        // Wrong sender key fails verification.
        assertFalse(frame.verify(bk.publicKeys));
        assertTrue(frame.verify(ak.publicKeys));
    }

    @Test public void carrierDeliversAfterMovingToDestination() throws Exception {
        String a = id(), carrier = id(), b = id();
        NodeKeys ak = keys("a"), bk = keys("b");
        RelayRouter ra = new RelayRouter(a, store("a")), rc = new RelayRouter(carrier, store("c")), rb = new RelayRouter(b, store("b"));
        ra.sender = (data, peer) -> { try { rc.accept(SealedFrame.decode(data, now), a, now); } catch (Exception e) { throw new RuntimeException(e); } };
        List<SealedFrame> received = new ArrayList<>();
        rc.sender = (data, peer) -> { try { if (peer.equals(b) && rb.accept(SealedFrame.decode(data, now), carrier, now) == RelayRouter.Outcome.FOR_ME) received.add(SealedFrame.decode(data, now)); } catch (Exception e) {} };
        ra.setPeers(new HashSet<>(java.util.List.of(carrier)), now); rc.setPeers(new HashSet<>(java.util.List.of(a)), now);
        Envelope e = Envelope.message(a, "carry me", b, null);
        ra.originate(SealedFrame.seal(e, ak, bk.publicKeys), now);
        assertEquals(1, rc.carriedCount(now)); assertTrue(received.isEmpty());
        rc.setPeers(new HashSet<>(java.util.List.of(b)), now);  // carrier meets B
        assertEquals(1, received.size());
        assertEquals("carry me", received.get(0).open(bk, b, ak.publicKeys, now).text());
    }

    @Test public void forgedFrameFromKnownSenderDropped() throws Exception {
        String a = id(), b = id(), relay = id();
        NodeKeys ak = keys("a"), impostor = keys("i"), bk = keys("b");
        RelayRouter router = new RelayRouter(relay, store("r"));
        router.keys = fid -> { try { return fid.equals(a) ? ak.publicKeys : null; } catch (Exception e) { return null; } };
        SealedFrame forged = SealedFrame.seal(Envelope.message(a, "fake", b, null), impostor, bk.publicKeys);
        try { router.accept(forged, id(), now); fail("forged frame accepted"); } catch (Exception expected) {}
        assertEquals(0, router.carriedCount(now));
    }

    @Test public void digestSkipsFramesPeerAlreadyHas() throws Exception {
        String a = id(), b = id();
        NodeKeys ak = keys("a"), bk = keys("b");
        RelayRouter router = new RelayRouter(a, store("a"));
        List<String> sent = new ArrayList<>();
        router.sender = (data, peer) -> { try { sent.add(SealedFrame.decode(data, now).id); } catch (Exception e) {} };
        SealedFrame f1 = SealedFrame.seal(Envelope.message(a, "one", b, null), ak, bk.publicKeys);
        SealedFrame f2 = SealedFrame.seal(Envelope.message(a, "two", b, null), ak, bk.publicKeys);
        router.originate(f1, now); router.originate(f2, now);
        router.markKnown(RelayDigest.of(new HashSet<>(java.util.List.of(f1.id))), b, now);
        sent.clear();
        router.setPeers(new HashSet<>(java.util.List.of(b)), now);
        assertTrue(sent.contains(f2.id)); assertFalse(sent.contains(f1.id));
        assertTrue(router.digest(now).contains(f1.id) && router.digest(now).contains(f2.id));
    }

    @Test public void relayStoreProtectsOwnAndAddressedFramesWhenClearing() throws Exception {
        String local = id(), o1 = id(), o2 = id();
        NodeKeys ak = keys("a"), bk = keys("b");
        RelayStore s = store("x");
        SealedFrame mine = SealedFrame.seal(Envelope.message(local, "mine", o1, null), ak, bk.publicKeys);
        SealedFrame toMe = SealedFrame.seal(Envelope.message(o1, "to me", local, null), ak, bk.publicKeys);
        SealedFrame carried = SealedFrame.seal(Envelope.message(o1, "carry", o2, null), ak, bk.publicKeys);
        assertTrue(s.insert(mine, local, now)); assertTrue(s.insert(toMe, local, now)); assertTrue(s.insert(carried, local, now));
        assertFalse(s.insert(carried, local, now));
        s.clearCarried(local);
        HashSet<String> ids = new HashSet<>(); for (SealedFrame f : s.active(now)) ids.add(f.id);
        assertTrue(ids.contains(mine.id)); assertTrue(ids.contains(toMe.id)); assertFalse(ids.contains(carried.id));
    }

    @Test public void contactCardLinkRoundTrips() throws Exception {
        String cid = id(); NodeKeys k = keys("a");
        ContactCard card = new ContactCard(cid, "Alice_1", k.publicKeys);
        ContactCard parsed = ContactCard.parse(card.link());
        assertEquals(cid, parsed.id); assertEquals("alice_1", parsed.username);
        assertEquals(k.publicKeys, parsed.keys); assertEquals(k.publicKeys.tag(), parsed.tag());
        try { ContactCard.parse("https://add?id=x"); fail("bad scheme accepted"); } catch (Exception expected) {}
    }

    @Test public void inviteProofBindsIdentitiesAndExpires() throws Exception {
        String from = id(), to = id(); NodeKeys a = keys("a"), b = keys("b");
        byte[] sig = InviteProof.sign(a, from, to, "@alice-1234", now);
        assertTrue(InviteProof.verify(sig, a.publicKeys, from, to, "@alice-1234", now, now + 1000));
        assertFalse(InviteProof.verify(sig, b.publicKeys, from, to, "@alice-1234", now, now));
        assertFalse(InviteProof.verify(sig, a.publicKeys, to, from, "@alice-1234", now, now));
        assertFalse(InviteProof.verify(sig, a.publicKeys, from, to, "@mallory", now, now));
        assertFalse(InviteProof.verify(sig, a.publicKeys, from, to, "@alice-1234", now, now + InviteProof.WINDOW + 1));
    }
}
