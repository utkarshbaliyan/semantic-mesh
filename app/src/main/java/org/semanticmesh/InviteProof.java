package org.semanticmesh;

/** Signed reconnect request between friends who already pinned each other's keys, matching the Apple app.
 *  Bound to both identities and the inviter's peer name; valid for two minutes; each signature used once. */
final class InviteProof {
    static final long WINDOW = 120_000;
    private InviteProof() {}
    private static byte[] message(String from, String to, String peerName, long time) {
        return Crypto.utf8("sm-invite-v1|" + from + "|" + to + "|" + peerName + "|" + time);
    }
    static byte[] sign(NodeKeys keys, String from, String to, String peerName, long time) {
        try { return keys.sign(message(from, to, peerName, time)); } catch (Exception e) { return null; }
    }
    static boolean verify(byte[] sig, PeerKeys keys, String from, String to, String peerName, long time, long now) {
        if (sig == null || Math.abs(now - time) > WINDOW) return false;
        return Crypto.verify(keys.signRaw(), message(from, to, peerName, time), sig);
    }
}
