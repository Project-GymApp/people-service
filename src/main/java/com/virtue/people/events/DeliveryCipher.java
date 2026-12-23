package com.virtue.people.events;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
class DeliveryCipher {

    private static final String ALGORITHM = "AES/GCM/NoPadding";
    private static final int TAG_BYTES = 16;
    private static final int IV_BYTES = 12;

    record Sealed(byte[] ciphertext, byte[] iv, byte[] authTag) {
    }

    private final SecureRandom random = new SecureRandom();
    private final SecretKeySpec key;

    DeliveryCipher(@Value("${virtue.outbox.key}") String key) {
        byte[] bytes = Base64.getDecoder().decode(key.strip());
        if (bytes.length != 32) {
            throw new IllegalStateException("OUTBOX_KEY must be 32 bytes in base64");
        }
        this.key = new SecretKeySpec(bytes, "AES");
    }

    Sealed seal(String text, UUID rowId) {
        byte[] iv = new byte[IV_BYTES];
        random.nextBytes(iv);
        byte[] sealed = run(Cipher.ENCRYPT_MODE, iv, rowId, text.getBytes(StandardCharsets.UTF_8));
        int end = sealed.length - TAG_BYTES;
        return new Sealed(Arrays.copyOf(sealed, end), iv, Arrays.copyOfRange(sealed, end, sealed.length));
    }

    byte[] open(Sealed sealed, UUID rowId) {
        return run(Cipher.DECRYPT_MODE, sealed.iv(), rowId,
                ByteBuffer.allocate(sealed.ciphertext().length + TAG_BYTES)
                        .put(sealed.ciphertext()).put(sealed.authTag()).array());
    }

    private byte[] run(int mode, byte[] iv, UUID rowId, byte[] input) {
        try {
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(mode, key, new GCMParameterSpec(TAG_BYTES * 8, iv));
            cipher.updateAAD(rowId.toString().getBytes(StandardCharsets.UTF_8));
            return cipher.doFinal(input);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("A message could not be sealed or opened", e);
        }
    }
}
