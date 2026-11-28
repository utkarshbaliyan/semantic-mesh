package org.semanticmesh;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import java.io.File;
import java.util.Arrays;
import static org.junit.Assert.*;

public class CryptoTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();

    @Test public void nodeKeysPersistAndDeriveStableTag() throws Exception {
        File f = new File(temp.getRoot(), "node-keys.json");
        NodeKeys a = new NodeKeys(f);
        NodeKeys reloaded = new NodeKeys(f);
        assertEquals(a.publicKeys, reloaded.publicKeys);
        assertTrue(a.publicKeys.tag().matches("[0-9A-F]{4}"));
        assertEquals(a.publicKeys.tag(), PeerKeys.tagForSign(a.publicKeys.sign));
        assertEquals("----", PeerKeys.tagForSign("not-base64!!"));
    }

    @Test public void signVerifyRoundTripAndTamperRejected() throws Exception {
        NodeKeys node = new NodeKeys(new File(temp.getRoot(), "k.json"));
        byte[] msg = "authenticate me".getBytes();
        byte[] sig = node.sign(msg);
        assertTrue(Crypto.verify(node.publicKeys.signRaw(), msg, sig));
        byte[] bad = msg.clone(); bad[0] ^= 1;
        assertFalse(Crypto.verify(node.publicKeys.signRaw(), bad, sig));
    }

    @Test public void agreementIsSymmetric() throws Exception {
        NodeKeys a = new NodeKeys(new File(temp.getRoot(), "a.json"));
        NodeKeys b = new NodeKeys(new File(temp.getRoot(), "b.json"));
        assertArrayEquals(a.sharedSecret(b.publicKeys.boxRaw()), b.sharedSecret(a.publicKeys.boxRaw()));
    }

    @Test public void rawPublicKeyEncodingRoundTrips() throws Exception {
        NodeKeys node = new NodeKeys(new File(temp.getRoot(), "k.json"));
        byte[] signRaw = node.publicKeys.signRaw();
        assertArrayEquals(signRaw, Crypto.signingPublicRaw(Crypto.signingPublicFromRaw(signRaw)));
        byte[] boxRaw = node.publicKeys.boxRaw();
        assertArrayEquals(boxRaw, Crypto.agreementPublicRaw(Crypto.agreementPublicFromRaw(boxRaw)));
    }

    @Test public void sealOpenWithHkdfKeyAndAad() throws Exception {
        NodeKeys a = new NodeKeys(new File(temp.getRoot(), "a.json"));
        NodeKeys b = new NodeKeys(new File(temp.getRoot(), "b.json"));
        byte[] secret = a.sharedSecret(b.publicKeys.boxRaw());
        byte[] key = Crypto.hkdf(secret, Crypto.utf8("semantic-mesh-relay-v2"), Crypto.utf8("from>to"), 32);
        byte[] aad = Crypto.utf8("header");
        byte[] box = Crypto.seal(key, "top secret".getBytes(), aad);
        assertEquals("top secret", new String(Crypto.open(key, box, aad)));
        try { Crypto.open(key, box, Crypto.utf8("wrong")); fail("bad aad accepted"); } catch (Exception expected) { }
    }
}
