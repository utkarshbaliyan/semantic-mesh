package org.semanticmesh;

import org.json.JSONArray;
import org.json.JSONObject;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Set;
import java.util.TreeSet;

/** A compact summary of held frame IDs exchanged when a relay link opens, so neither side resends frames the
 *  other already has. Small sets ship as an ID list; larger sets use a Bloom filter (no false negatives). */
final class RelayDigest {
    static final int LIST_THRESHOLD = 500;
    private final Set<String> ids;   // non-null for the list form
    private final byte[] bits;       // non-null for the Bloom form
    private final int k;

    private RelayDigest(Set<String> ids, byte[] bits, int k) { this.ids = ids; this.bits = bits; this.k = k; }

    static RelayDigest of(Set<String> frameIDs) {
        if (frameIDs.size() <= LIST_THRESHOLD) return new RelayDigest(new TreeSet<>(frameIDs), null, 0);
        int bytes = Math.min(1_000_000, Math.max(1024, frameIDs.size() * 10 / 8));
        byte[] filter = new byte[bytes]; int hashes = 5;
        for (String id : frameIDs) setBits(id, hashes, bytes * 8, filter);
        return new RelayDigest(null, filter, hashes);
    }
    boolean contains(String id) {
        if (ids != null) return ids.contains(id);
        if (bits == null || bits.length == 0) return false;
        boolean[] present = { true };
        eachBit(id, k, bits.length * 8, index -> { if ((bits[index >> 3] & (1 << (index & 7))) == 0) present[0] = false; });
        return present[0];
    }
    byte[] encoded() throws Exception {
        JSONObject j = new JSONObject().put("v", 1).put("kind", "digest");
        if (ids != null) { JSONArray a = new JSONArray(); for (String id : ids) a.put(id); j.put("ids", a); }
        else { j.put("bits", Base64.getEncoder().encodeToString(bits)).put("k", k); }
        byte[] data = j.toString().getBytes(StandardCharsets.UTF_8);
        if (data.length > Envelope.MAX_BYTES * 8) throw new Exception("Digest too large.");
        return data;
    }
    static RelayDigest decode(byte[] data) throws Exception {
        if (data.length > Envelope.MAX_BYTES * 8) throw new Exception("Digest too large.");
        JSONObject j = new JSONObject(new String(data, StandardCharsets.UTF_8));
        if (j.getInt("v") != 1 || !"digest".equals(j.getString("kind"))) throw new Exception("Invalid digest.");
        if (j.has("ids")) {
            JSONArray a = j.getJSONArray("ids"); if (a.length() > 5000) throw new Exception("Digest too large.");
            Set<String> set = new TreeSet<>(); for (int i = 0; i < a.length(); i++) set.add(a.getString(i));
            return new RelayDigest(set, null, 0);
        }
        byte[] bits = Base64.getDecoder().decode(j.getString("bits")); int k = j.getInt("k");
        if (bits.length > 1_000_000 || k <= 0 || k > 16) throw new Exception("Invalid digest.");
        return new RelayDigest(null, bits, k);
    }
    private interface IntConsumer { void accept(int i); }
    private static void eachBit(String id, int k, int bits, IntConsumer body) {
        if (bits <= 0) return;
        for (int i = 0; i < k; i++) {
            try {
                byte[] d = Crypto.sha256(Crypto.utf8(id + "|" + i));
                long v = 0; for (int b = 0; b < 8; b++) v = (v << 8) | (d[b] & 0xffL);
                body.accept((int) (Long.remainderUnsigned(v, bits)));
            } catch (Exception ignored) {}
        }
    }
    private static void setBits(String id, int k, int bits, byte[] filter) {
        eachBit(id, k, bits, index -> filter[index >> 3] |= (1 << (index & 7)));
    }
}
