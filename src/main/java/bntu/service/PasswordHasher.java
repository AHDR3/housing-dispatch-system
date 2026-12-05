package bntu.service;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;

final class PasswordHasher {
    private static final int ITERATIONS = 600_000;
    private static final int KEY_BITS = 256;

    boolean matches(String password, byte[] salt, byte[] expectedHash) {
        char[] characters = password.toCharArray();
        PBEKeySpec key = new PBEKeySpec(characters, salt, ITERATIONS, KEY_BITS);
        Arrays.fill(characters, '\0');

        try {
            byte[] actualHash = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(key).getEncoded();
            try {
                return MessageDigest.isEqual(actualHash, expectedHash);
            } finally {
                Arrays.fill(actualHash, (byte) 0);
            }
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Не удалось проверить пароль.", e);
        } finally {
            key.clearPassword();
        }
    }
}
