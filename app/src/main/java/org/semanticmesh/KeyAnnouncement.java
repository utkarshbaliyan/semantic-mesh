package org.semanticmesh;

import org.json.JSONObject;
import java.nio.charset.StandardCharsets;

/** Sent once over each approved direct link so both sides can pin each other's keys. Matches the Apple app. */
final class KeyAnnouncement {
    final String id;
    final PeerKeys keys;
    KeyAnnouncement(String id, PeerKeys keys) { this.id = id; this.keys = keys; }
    byte[] encoded() throws Exception {
        return new JSONObject().put("v", 2).put("kind", "keys").put("id", id).put("keys", keys.toJson())
            .toString().getBytes(StandardCharsets.UTF_8);
    }
    static KeyAnnouncement decode(byte[] data) throws Exception {
        if (data.length == 0 || data.length > 1024) throw new Exception("Invalid key announcement.");
        JSONObject j = new JSONObject(new String(data, StandardCharsets.UTF_8));
        if (j.getInt("v") != 2 || !"keys".equals(j.getString("kind"))) throw new Exception("Invalid key announcement.");
        PeerKeys keys = PeerKeys.fromJson(j.getJSONObject("keys"));
        return new KeyAnnouncement(Envelope.uuid(j.getString("id")), keys);
    }
}
