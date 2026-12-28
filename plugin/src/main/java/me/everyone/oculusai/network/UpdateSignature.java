package me.everyone.oculusai.network;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.Locale;

/**
 * Checks that a release was signed offline by the maintainer. The service only relays the
 * signature, so taking over the service is not enough to ship code to customer servers.
 */
final class UpdateSignature {

    private static final String RESOURCE = "/update-key.pub";
    private static final UpdateSignature SHIPPED = load();

    private final PublicKey key;

    UpdateSignature(PublicKey key) {
        this.key = key;
    }

    static UpdateSignature shipped() {
        return SHIPPED;
    }

    boolean ready() {
        return key != null;
    }

    /** The exact bytes api/tools/sign_release.py signs. */
    static byte[] message(String version, String flavour, String sha256) {
        return ("oculusai-plugin\n" + version + "\n" + flavour + "\n"
                + sha256.toLowerCase(Locale.ROOT) + "\n").getBytes(StandardCharsets.UTF_8);
    }

    boolean verify(String version, String flavour, String sha256, String signature) {
        if (key == null || version == null || flavour == null || sha256 == null || signature == null
                || signature.isBlank() || !sha256.matches("[0-9a-fA-F]{64}")) {
            return false;
        }
        try {
            Signature verifier = Signature.getInstance("Ed25519");
            verifier.initVerify(key);
            verifier.update(message(version, flavour, sha256));
            return verifier.verify(Base64.getDecoder().decode(signature.trim()));
        } catch (GeneralSecurityException | IllegalArgumentException invalid) {
            return false;
        }
    }

    static PublicKey parse(String text) throws GeneralSecurityException {
        String body = text.replaceAll("-----[A-Z ]+-----", "").replaceAll("\\s", "");
        return KeyFactory.getInstance("Ed25519")
                .generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(body)));
    }

    private static UpdateSignature load() {
        try (InputStream in = UpdateSignature.class.getResourceAsStream(RESOURCE)) {
            return new UpdateSignature(in == null ? null
                    : parse(new String(in.readAllBytes(), StandardCharsets.US_ASCII)));
        } catch (IOException | GeneralSecurityException | IllegalArgumentException unreadable) {
            return new UpdateSignature(null);
        }
    }
}
