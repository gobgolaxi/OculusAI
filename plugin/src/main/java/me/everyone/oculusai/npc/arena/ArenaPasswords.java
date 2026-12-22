package me.everyone.oculusai.npc.arena;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Properties;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

final class ArenaPasswords {
    private static final int ITERATIONS = 600_000;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final Path file;
    private final Properties entries = new Properties();

    ArenaPasswords(Path file) throws IOException {
        this.file = file;
        if (Files.exists(file)) {
            try (var input = Files.newInputStream(file)) {
                entries.load(input);
            }
        }
    }

    boolean registered(String name) {
        return entries.containsKey(name);
    }

    boolean verify(String name, String password) throws GeneralSecurityException {
        String entry = entries.getProperty(name);
        if (entry == null) return false;
        String[] parts = entry.split(":", 2);
        byte[] salt = Base64.getDecoder().decode(parts[0]);
        byte[] expected = Base64.getDecoder().decode(parts[1]);
        return MessageDigest.isEqual(expected, hash(password, salt));
    }

    boolean register(String name, String password) throws IOException, GeneralSecurityException {
        byte[] salt = new byte[16];
        RANDOM.nextBytes(salt);
        var encoder = Base64.getEncoder();
        String entry = encoder.encodeToString(salt) + ":" + encoder.encodeToString(hash(password, salt));
        synchronized (entries) {
            if (registered(name)) return false;
            Properties updated = new Properties();
            updated.putAll(entries);
            updated.setProperty(name, entry);
            Path temp = Files.createTempFile(file.getParent(), "arena-accounts-", ".tmp");
            try {
                try (var output = Files.newOutputStream(temp)) {
                    updated.store(output, null);
                }
                Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                entries.setProperty(name, entry);
            } finally {
                Files.deleteIfExists(temp);
            }
            return true;
        }
    }

    private static byte[] hash(String password, byte[] salt) throws GeneralSecurityException {
        PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, ITERATIONS, 256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } finally {
            spec.clearPassword();
        }
    }
}
