package org.semanticmesh;

import org.json.JSONObject;
import java.util.Base64;
import java.util.Objects;

/** A contact's public keys (Ed25519 signing + X25519 agreement), base64-encoded like the Apple app. */
final class PeerKeys {
    final String sign;
    final String box;
    PeerKeys(String sign, String box) throws Exception { this.sign = sign; this.box = box; validate(); }
    void validate() throws Exception {
        byte[] s = Base64.getDecoder().decode(sign), b = Base64.getDecoder().decode(box);
        if (s.length != 32 || b.length != 32) throw new Exception("Invalid contact keys.");
        Crypto.signingPublicFromRaw(s); Crypto.agreementPublicFromRaw(b);
    }
    byte[] signRaw() { return Base64.getDecoder().decode(sign); }
    byte[] boxRaw() { return Base64.getDecoder().decode(box); }

    /** Stable short tag shown as username#TAG: first 4 hex chars (uppercase) of SHA-256 of the raw signing key. */
    String tag() { return tagForSign(sign); }
    static String tagForSign(String sign) {
        try {
            byte[] raw = Base64.getDecoder().decode(sign);
            if (raw.length != 32) return "----";
            byte[] d = Crypto.sha256(raw);
            return String.format("%02X%02X", d[0], d[1]);
        } catch (Exception e) { return "----"; }
    }
    /** Short code people compare in person. */
    String fingerprint() {
        try {
            byte[] d = Crypto.sha256(Crypto.utf8(sign + "|" + box));
            StringBuilder hex = new StringBuilder();
            for (int i = 0; i < 6; i++) hex.append(String.format("%02X", d[i]));
            StringBuilder out = new StringBuilder();
            for (int i = 0; i < hex.length(); i += 4) { if (i > 0) out.append(' '); out.append(hex, i, Math.min(i + 4, hex.length())); }
            return out.toString();
        } catch (Exception e) { return "unavailable"; }
    }
    JSONObject toJson() throws Exception { return new JSONObject().put("sign", sign).put("box", box); }
    static PeerKeys fromJson(JSONObject j) throws Exception { return new PeerKeys(j.getString("sign"), j.getString("box")); }
    @Override public boolean equals(Object o) { return o instanceof PeerKeys && ((PeerKeys) o).sign.equals(sign) && ((PeerKeys) o).box.equals(box); }
    @Override public int hashCode() { return Objects.hash(sign, box); }
}
