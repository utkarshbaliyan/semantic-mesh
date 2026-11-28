package org.semanticmesh;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.interfaces.*;
import java.security.spec.*;
import java.util.Arrays;
import javax.crypto.*;
import javax.crypto.spec.*;

/**
 * Curve25519 primitives matching the Apple app's CryptoKit use, with raw 32-byte key encodings
 * (RFC 8032 Ed25519, RFC 7748 X25519) so the wire format is identical across platforms.
 * Needs Android API 33+ for the X25519/Ed25519 providers.
 */
final class Crypto {
    private Crypto() {}

    // --- Ed25519 signing -----------------------------------------------------------------------
    static KeyPair generateSigning() throws Exception { return KeyPairGenerator.getInstance("Ed25519").generateKeyPair(); }

    /** 32-byte little-endian Y with the x-sign in the top bit of the last byte (CryptoKit rawRepresentation). */
    static byte[] signingPublicRaw(PublicKey key) {
        EdECPoint point = ((EdECPublicKey) key).getPoint();
        byte[] y = toFixedLE(point.getY(), 32);
        if (point.isXOdd()) y[31] |= (byte) 0x80;
        return y;
    }
    static PublicKey signingPublicFromRaw(byte[] raw) throws Exception {
        if (raw.length != 32) throw new GeneralSecurityException("bad Ed25519 key");
        byte[] le = raw.clone();
        boolean xOdd = (le[31] & 0x80) != 0; le[31] &= 0x7f;
        BigInteger y = fromLE(le);
        EdECPoint point = new EdECPoint(xOdd, y);
        KeyFactory kf = KeyFactory.getInstance("Ed25519");
        return kf.generatePublic(new EdECPublicKeySpec(NamedParameterSpec.ED25519, point));
    }
    static byte[] signingPrivateRaw(PrivateKey key) { return ((EdECPrivateKey) key).getBytes().orElseThrow().clone(); }
    static PrivateKey signingPrivateFromRaw(byte[] seed) throws Exception {
        return KeyFactory.getInstance("Ed25519").generatePrivate(new EdECPrivateKeySpec(NamedParameterSpec.ED25519, seed));
    }
    static byte[] sign(PrivateKey key, byte[] data) throws Exception {
        Signature s = Signature.getInstance("Ed25519"); s.initSign(key); s.update(data); return s.sign();
    }
    static boolean verify(byte[] rawPublic, byte[] data, byte[] sig) {
        try {
            Signature s = Signature.getInstance("Ed25519"); s.initVerify(signingPublicFromRaw(rawPublic)); s.update(data); return s.verify(sig);
        } catch (Exception e) { return false; }
    }

    // --- X25519 key agreement ------------------------------------------------------------------
    static KeyPair generateAgreement() throws Exception { return KeyPairGenerator.getInstance("X25519").generateKeyPair(); }
    static byte[] agreementPublicRaw(PublicKey key) { return toFixedLE(((XECPublicKey) key).getU(), 32); }
    static PublicKey agreementPublicFromRaw(byte[] raw) throws Exception {
        if (raw.length != 32) throw new GeneralSecurityException("bad X25519 key");
        byte[] le = raw.clone(); le[31] &= 0x7f; // clear unused high bit per RFC 7748
        return KeyFactory.getInstance("X25519").generatePublic(new XECPublicKeySpec(NamedParameterSpec.X25519, fromLE(le)));
    }
    static byte[] agreementPrivateRaw(PrivateKey key) { return ((XECPrivateKey) key).getScalar().orElseThrow().clone(); }
    static PrivateKey agreementPrivateFromRaw(byte[] scalar) throws Exception {
        return KeyFactory.getInstance("X25519").generatePrivate(new XECPrivateKeySpec(NamedParameterSpec.X25519, scalar.clone()));
    }
    static byte[] sharedSecret(PrivateKey priv, byte[] remoteRawPublic) throws Exception {
        KeyAgreement ka = KeyAgreement.getInstance("X25519"); ka.init(priv); ka.doPhase(agreementPublicFromRaw(remoteRawPublic), true);
        return ka.generateSecret();
    }

    // --- HKDF-SHA256 (RFC 5869), matching CryptoKit hkdfDerivedSymmetricKey -------------------
    static byte[] hkdf(byte[] ikm, byte[] salt, byte[] info, int length) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(salt.length == 0 ? new byte[32] : salt, "HmacSHA256"));
        byte[] prk = mac.doFinal(ikm);
        byte[] out = new byte[length]; byte[] t = new byte[0]; int pos = 0; byte counter = 1;
        while (pos < length) {
            mac.init(new SecretKeySpec(prk, "HmacSHA256")); mac.update(t); mac.update(info); mac.update(counter);
            t = mac.doFinal();
            int n = Math.min(t.length, length - pos); System.arraycopy(t, 0, out, pos, n); pos += n; counter++;
        }
        return out;
    }

    // --- ChaCha20-Poly1305, combined = nonce(12) | ciphertext | tag(16) ------------------------
    static byte[] seal(byte[] key, byte[] plain, byte[] aad) throws Exception {
        byte[] nonce = new byte[12]; new SecureRandom().nextBytes(nonce);
        Cipher c = Cipher.getInstance("ChaCha20-Poly1305");
        c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "ChaCha20"), new IvParameterSpec(nonce));
        if (aad != null) c.updateAAD(aad);
        byte[] ct = c.doFinal(plain);
        byte[] out = new byte[12 + ct.length]; System.arraycopy(nonce, 0, out, 0, 12); System.arraycopy(ct, 0, out, 12, ct.length);
        return out;
    }
    static byte[] open(byte[] key, byte[] combined, byte[] aad) throws Exception {
        if (combined.length < 12 + 16) throw new GeneralSecurityException("short box");
        byte[] nonce = Arrays.copyOfRange(combined, 0, 12);
        byte[] ct = Arrays.copyOfRange(combined, 12, combined.length);
        Cipher c = Cipher.getInstance("ChaCha20-Poly1305");
        c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "ChaCha20"), new IvParameterSpec(nonce));
        if (aad != null) c.updateAAD(aad);
        return c.doFinal(ct);
    }

    static byte[] sha256(byte[] data) throws Exception { return MessageDigest.getInstance("SHA-256").digest(data); }
    static byte[] utf8(String s) { return s.getBytes(StandardCharsets.UTF_8); }

    // --- little-endian <-> BigInteger helpers --------------------------------------------------
    private static byte[] toFixedLE(BigInteger value, int size) {
        byte[] be = value.toByteArray(); // big-endian, possibly with sign byte / short
        byte[] le = new byte[size];
        int j = 0;
        for (int i = be.length - 1; i >= 0 && j < size; i--, j++) le[j] = be[i];
        return le;
    }
    private static BigInteger fromLE(byte[] le) {
        byte[] be = new byte[le.length + 1]; // leading 0 keeps it positive
        for (int i = 0; i < le.length; i++) be[be.length - 1 - i] = le[i];
        return new BigInteger(be);
    }
}
