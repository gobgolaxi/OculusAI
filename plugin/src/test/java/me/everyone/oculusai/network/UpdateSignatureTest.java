package me.everyone.oculusai.network;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UpdateSignatureTest {

    private static final String SHA = "ab".repeat(32);

    private static String sign(KeyPair pair, String version, String flavour, String sha) throws Exception {
        Signature signer = Signature.getInstance("Ed25519");
        signer.initSign(pair.getPrivate());
        signer.update(UpdateSignature.message(version, flavour, sha));
        return Base64.getEncoder().encodeToString(signer.sign());
    }

    @Test
    void acceptsOnlyTheSignedRelease() throws Exception {
        KeyPair pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        UpdateSignature check = new UpdateSignature(pair.getPublic());
        String signature = sign(pair, "2.13.0", "1.21.4", SHA);
        assertTrue(check.verify("2.13.0", "1.21.4", SHA, signature));
        assertTrue(check.verify("2.13.0", "1.21.4", SHA.toUpperCase(), signature));
        assertFalse(check.verify("2.13.1", "1.21.4", SHA, signature));
        assertFalse(check.verify("2.13.0", "1.16.5", SHA, signature));
        assertFalse(check.verify("2.13.0", "1.21.4", "cd".repeat(32), signature));
    }

    @Test
    void refusesMissingOrForeignSignatures() throws Exception {
        KeyPair pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        KeyPair other = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        UpdateSignature check = new UpdateSignature(pair.getPublic());
        assertFalse(check.verify("2.13.0", "1.21.4", SHA, sign(other, "2.13.0", "1.21.4", SHA)));
        assertFalse(check.verify("2.13.0", "1.21.4", SHA, ""));
        assertFalse(check.verify("2.13.0", "1.21.4", SHA, "not base64!"));
        assertFalse(check.verify("2.13.0", "1.21.4", "", sign(pair, "2.13.0", "1.21.4", "")));
        assertFalse(new UpdateSignature(null).verify("2.13.0", "1.21.4", SHA,
                sign(pair, "2.13.0", "1.21.4", SHA)));
    }

    @Test
    void releaseKeyIsShipped() {
        assertTrue(UpdateSignature.shipped().ready(), "src/main/resources/update-key.pub is missing or unreadable");
    }
}
