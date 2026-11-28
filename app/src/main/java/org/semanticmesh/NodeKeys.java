package org.semanticmesh;

import org.json.JSONObject;
import java.io.File;
import java.security.KeyPair;
import java.security.PrivateKey;
import java.util.Base64;

/** This device's long-term Curve25519 private keys, persisted as base64 raw representations.
 *  The public keys are stored alongside (this file never leaves the device); on-wire PeerKeys use the
 *  same raw 32-byte encoding as the Apple app. */
final class NodeKeys {
    private final PrivateKey signing;
    private final PrivateKey agreement;
    final PeerKeys publicKeys;

    NodeKeys(File file) throws Exception {
        if (file.exists()) {
            JSONObject j = new JSONObject(Storage.read(file));
            signing = Crypto.signingPrivateFromRaw(Base64.getDecoder().decode(j.getString("sign")));
            agreement = Crypto.agreementPrivateFromRaw(Base64.getDecoder().decode(j.getString("box")));
            publicKeys = new PeerKeys(j.getString("signPub"), j.getString("boxPub"));
        } else {
            KeyPair s = Crypto.generateSigning(), a = Crypto.generateAgreement();
            signing = s.getPrivate(); agreement = a.getPrivate();
            String signPub = Base64.getEncoder().encodeToString(Crypto.signingPublicRaw(s.getPublic()));
            String boxPub = Base64.getEncoder().encodeToString(Crypto.agreementPublicRaw(a.getPublic()));
            publicKeys = new PeerKeys(signPub, boxPub);
            Storage.writeAtomic(file, new JSONObject()
                .put("sign", Base64.getEncoder().encodeToString(Crypto.signingPrivateRaw(signing)))
                .put("box", Base64.getEncoder().encodeToString(Crypto.agreementPrivateRaw(agreement)))
                .put("signPub", signPub).put("boxPub", boxPub).toString());
        }
    }
    byte[] sign(byte[] data) throws Exception { return Crypto.sign(signing, data); }
    byte[] sharedSecret(byte[] remoteBoxRaw) throws Exception { return Crypto.sharedSecret(agreement, remoteBoxRaw); }
}
