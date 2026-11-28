package org.semanticmesh;

import org.json.JSONObject;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/** An end-to-end encrypted, signed envelope any device may carry toward `to`. Wire format matches the
 *  Apple app: X25519+HKDF-SHA256 key, ChaCha20-Poly1305 body, Ed25519 signature over the routing header. */
final class SealedFrame {
    static final int MAX_INNER_BYTES = 10_000;
    final JSONObject json;
    final String id, from, to;
    final long created, expires;
    final int hops;
    final String box, sig;

    SealedFrame(JSONObject j) throws Exception {
        this.json = j;
        if (j.getInt("v") != 2 || !"sealed".equals(j.getString("kind"))) throw new Exception("Invalid relayed message.");
        id = Envelope.uuid(j.getString("id")); from = Envelope.uuid(j.getString("sender"));
        to = Envelope.uuid(j.getString("to"));
        created = j.getLong("created"); expires = j.getLong("expires"); hops = j.getInt("hops");
        box = j.getString("box"); sig = j.getString("sig");
    }
    void validate(long now) throws Exception {
        if (from.equals(to) || hops < 0 || hops > 8 || created < 0 || created > now + 300_000
                || expires <= created || expires - created > Envelope.MAX_LIFETIME) throw new Exception("Invalid relayed message.");
        byte[] b = Base64.getDecoder().decode(box), s = Base64.getDecoder().decode(sig);
        if (b.length <= 28 || b.length > MAX_INNER_BYTES + 28 || s.length != 64) throw new Exception("Invalid relayed message.");
    }

    static String frameID(String innerID, String to) throws Exception {
        byte[] d = Crypto.sha256(Crypto.utf8("sm-frame|" + innerID + "|" + to));
        StringBuilder hex = new StringBuilder();
        for (int i = 0; i < 16; i++) hex.append(String.format("%02x", d[i] & 0xff));
        String h = hex.toString();
        return h.substring(0, 8) + "-" + h.substring(8, 12) + "-" + h.substring(12, 16) + "-" + h.substring(16, 20) + "-" + h.substring(20, 32);
    }
    private static byte[] header(String id, String from, String to, long created, long expires) {
        return Crypto.utf8("sm-relay-v2|" + id + "|" + from + "|" + to + "|" + created + "|" + expires);
    }
    private static byte[] key(NodeKeys keys, byte[] remoteBoxRaw, String from, String to) throws Exception {
        return Crypto.hkdf(keys.sharedSecret(remoteBoxRaw), Crypto.utf8("semantic-mesh-relay-v2"), Crypto.utf8(from + ">" + to), 32);
    }

    static SealedFrame seal(Envelope e, NodeKeys keys, PeerKeys recipient) throws Exception {
        String to = e.to();
        if (to == null || to.equals(e.sender())) throw new Exception("Invalid relayed message.");
        JSONObject inner = new JSONObject(e.json.toString()).put("hops", 0);
        byte[] plain = inner.toString().getBytes(StandardCharsets.UTF_8);
        if (plain.length > MAX_INNER_BYTES) throw new Exception("Message exceeds the frame limit.");
        String id = frameID(e.id(), to);
        byte[] aad = header(id, e.sender(), to, e.created(), e.json.getLong("expires"));
        byte[] combined = Crypto.seal(key(keys, recipient.boxRaw(), e.sender(), to), plain, aad);
        String box = Base64.getEncoder().encodeToString(combined);
        byte[] signed = concat(aad, Crypto.utf8(box));
        String sig = Base64.getEncoder().encodeToString(keys.sign(signed));
        JSONObject j = new JSONObject().put("v", 2).put("kind", "sealed").put("id", id).put("sender", e.sender())
            .put("to", to).put("created", e.created()).put("expires", e.json.getLong("expires")).put("hops", 0)
            .put("box", box).put("sig", sig);
        SealedFrame frame = new SealedFrame(j); frame.validate(Envelope.now()); return frame;
    }
    boolean verify(PeerKeys sender) {
        try { return Crypto.verify(sender.signRaw(), concat(header(id, from, to, created, expires), Crypto.utf8(box)), Base64.getDecoder().decode(sig)); }
        catch (Exception e) { return false; }
    }
    Envelope open(NodeKeys keys, String local, PeerKeys sender, long now) throws Exception {
        validate(now);
        if (!to.equals(local) || !verify(sender)) throw new Exception("Relayed message failed verification and was dropped.");
        byte[] plain = Crypto.open(key(keys, sender.boxRaw(), from, to), Base64.getDecoder().decode(box), header(id, from, to, created, expires));
        Envelope e = Envelope.decode(plain);
        if (!e.sender().equals(from) || !to.equals(e.to()) || e.created() != created || e.json.getLong("expires") != expires
                || !frameID(e.id(), to).equals(id)) throw new Exception("Invalid relayed message.");
        return e;
    }
    SealedFrame forwarded() throws Exception {
        if (hops >= 8) throw new Exception("Message reached the hop limit.");
        return new SealedFrame(new JSONObject(json.toString()).put("hops", hops + 1));
    }
    byte[] encoded() throws Exception {
        byte[] data = json.toString().getBytes(StandardCharsets.UTF_8);
        if (data.length > Envelope.MAX_BYTES) throw new Exception("Message exceeds the frame limit.");
        return data;
    }
    static SealedFrame decode(byte[] data, long now) throws Exception {
        if (data.length == 0 || data.length > Envelope.MAX_BYTES) throw new Exception("Message exceeds the frame limit.");
        SealedFrame f = new SealedFrame(new JSONObject(new String(data, StandardCharsets.UTF_8))); f.validate(now); return f;
    }
    private static byte[] concat(byte[] a, byte[] b) {
        byte[] out = new byte[a.length + b.length]; System.arraycopy(a, 0, out, 0, a.length); System.arraycopy(b, 0, out, a.length, b.length); return out;
    }
}
