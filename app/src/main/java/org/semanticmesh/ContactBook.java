package org.semanticmesh;

import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Your username plus the people whose chat requests were accepted. Thread-safe. */
final class ContactBook {
    static final int MAX_NICKNAME = 40;
    private final File file;
    private String username;
    private List<ChatProfile> contacts = new ArrayList<>();
    /** Local-only display names per contact id; never sent to anyone. */
    private Map<String, String> nicknames = new HashMap<>();
    /** Pinned public keys (trust on first use) and QR/link-verified contact ids. */
    private Map<String, PeerKeys> keys = new HashMap<>();
    private Set<String> verified = new HashSet<>();

    ContactBook(File file, String defaultUsername) throws Exception {
        this.file = file;
        if (file.exists()) {
            JSONObject j = new JSONObject(Storage.read(file));
            username = ChatProfile.normalize(j.getString("username"));
            JSONArray a = j.getJSONArray("contacts");
            if (a.length() > 500) throw new Exception("Contact limit reached.");
            for (int i = 0; i < a.length(); i++) contacts.add(ChatProfile.fromJson(a.getJSONObject(i)));
            JSONObject n = j.optJSONObject("nicknames");
            if (n != null) for (java.util.Iterator<String> it = n.keys(); it.hasNext(); ) { String k = it.next(); nicknames.put(k, n.getString(k)); }
            nicknames.keySet().removeIf(id -> profile(id) == null);
            JSONObject k = j.optJSONObject("keys");
            if (k != null) for (java.util.Iterator<String> it = k.keys(); it.hasNext(); ) { String id = it.next(); if (profile(id) != null) keys.put(id, PeerKeys.fromJson(k.getJSONObject(id))); }
            JSONArray v = j.optJSONArray("verified");
            if (v != null) for (int i = 0; i < v.length(); i++) if (profile(v.getString(i)) != null) verified.add(v.getString(i));
        } else {
            username = ChatProfile.normalize(defaultUsername);
            save();
        }
    }
    synchronized PeerKeys keys(String id) { return keys.get(id); }
    synchronized boolean isVerified(String id) { return verified.contains(id); }
    synchronized String tag(String id) { PeerKeys k = keys.get(id); return k == null ? null : k.tag(); }
    synchronized boolean reachableViaMesh(String id) { return keys.containsKey(id); }
    /** Trust on first use: the first keys over an approved link are pinned; a later change is refused. */
    synchronized boolean pin(PeerKeys k, String id) throws Exception {
        k.validate();
        if (profile(id) == null) throw new Exception("Invalid peer identity.");
        PeerKeys old = keys.get(id);
        if (old != null) { if (!old.equals(k)) throw new Exception("Contact keys changed. Possible impersonation: message rejected."); return false; }
        keys.put(id, k); save(); return true;
    }
    /** Adds a contact from a verified QR/link card: pins its keys and marks it verified. */
    synchronized void addVerified(ContactCard card) throws Exception {
        accept(new ChatProfile(card.id, card.username));
        pin(card.keys, card.id);
        verified.add(card.id); save();
    }
    synchronized String nickname(String id) { return nicknames.get(id); }
    /** The name shown in the UI: a local nickname if set, otherwise the contact's chosen username. */
    synchronized String displayName(String id) {
        String nick = nicknames.get(id);
        if (nick != null) return nick;
        ChatProfile p = profile(id);
        return p != null ? p.username : id.substring(0, Math.min(8, id.length()));
    }
    synchronized void setNickname(String id, String raw) throws Exception {
        if (profile(id) == null) throw new Exception("Unknown contact.");
        String trimmed = raw == null ? "" : raw.trim();
        if (trimmed.length() > MAX_NICKNAME) throw new Exception("Nickname too long.");
        if (trimmed.isEmpty()) nicknames.remove(id); else nicknames.put(id, trimmed);
        save();
    }
    synchronized String username() { return username; }
    synchronized List<ChatProfile> contacts() {
        List<ChatProfile> sorted = new ArrayList<>(contacts);
        sorted.sort((a, b) -> a.username.equals(b.username) ? a.id.compareTo(b.id) : a.username.compareTo(b.username));
        return sorted;
    }
    synchronized ChatProfile profile(String id) {
        for (ChatProfile c : contacts) if (c.id.equals(id)) return c;
        return null;
    }
    synchronized void setUsername(String raw) throws Exception {
        username = ChatProfile.normalize(raw); save();
    }
    /** Adds a contact, or refreshes the username of an existing one. */
    synchronized void accept(ChatProfile profile) throws Exception {
        List<ChatProfile> next = new ArrayList<>();
        for (ChatProfile c : contacts) if (!c.id.equals(profile.id)) next.add(c);
        if (next.size() >= 500) throw new Exception("Contact limit reached.");
        next.add(profile);
        contacts = next; save();
    }
    /** Direct envelopes are accepted only from a saved contact, addressed to this device. */
    synchronized boolean allows(Envelope e, String local, String peer) throws Exception {
        return profile(peer) != null && e.sender().equals(peer) && local.equals(e.to()) && !e.sender().equals(local);
    }
    private void save() throws Exception {
        JSONArray a = new JSONArray();
        for (ChatProfile c : contacts) a.put(c.toJson());
        JSONObject n = new JSONObject();
        for (Map.Entry<String, String> e : nicknames.entrySet()) n.put(e.getKey(), e.getValue());
        JSONObject k = new JSONObject();
        for (Map.Entry<String, PeerKeys> e : keys.entrySet()) k.put(e.getKey(), e.getValue().toJson());
        JSONArray v = new JSONArray();
        for (String id : verified) v.put(id);
        Storage.writeAtomic(file, new JSONObject().put("username", username).put("contacts", a)
            .put("nicknames", n).put("keys", k).put("verified", v).toString());
    }
}
