package org.semanticmesh;

import java.net.URI;
import java.nio.charset.StandardCharsets;

/** A contact's full identity, shared out-of-band as an sm://add link / QR code, matching the Apple app. */
final class ContactCard {
    final String id;
    final String username;
    final PeerKeys keys;
    ContactCard(String id, String username, PeerKeys keys) throws Exception {
        this.id = Envelope.uuid(id).toLowerCase(java.util.Locale.ROOT);
        this.username = ChatProfile.normalize(username);
        this.keys = keys; keys.validate();
    }
    String tag() { return keys.tag(); }
    String link() {
        return "sm://add?id=" + id + "&sign=" + escape(keys.sign) + "&box=" + escape(keys.box) + "&name=" + escape(username);
    }
    static ContactCard parse(String raw) throws Exception {
        String trimmed = raw == null ? "" : raw.trim();
        if (trimmed.length() > 2048) throw new Exception("Invalid contact code.");
        URI uri = new URI(trimmed);
        if (!"sm".equals(uri.getScheme()) || !"add".equals(uri.getHost()) || uri.getRawQuery() == null) throw new Exception("Invalid contact code.");
        String id = null, sign = null, box = null, name = null;
        for (String pair : uri.getRawQuery().split("&")) {
            int eq = pair.indexOf('='); if (eq < 0) continue;
            String k = pair.substring(0, eq), v = unescape(pair.substring(eq + 1));
            switch (k) { case "id": id = v; break; case "sign": sign = v; break; case "box": box = v; break; case "name": name = v; break; }
        }
        if (id == null || sign == null || box == null || name == null) throw new Exception("Invalid contact code.");
        return new ContactCard(id, name, new PeerKeys(sign, box));
    }
    /** Percent-encode everything outside the unreserved set [A-Za-z0-9-_.], matching the Apple app. */
    private static String escape(String s) {
        StringBuilder out = new StringBuilder();
        for (byte b : s.getBytes(StandardCharsets.UTF_8)) {
            char c = (char) (b & 0xff);
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '-' || c == '_' || c == '.') out.append(c);
            else out.append('%').append(String.format("%02X", b & 0xff));
        }
        return out.toString();
    }
    private static String unescape(String s) {
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '%' && i + 2 < s.length()) { bytes.write(Integer.parseInt(s.substring(i + 1, i + 3), 16)); i += 2; }
            else bytes.write((byte) c);
        }
        return new String(bytes.toByteArray(), StandardCharsets.UTF_8);
    }
}
