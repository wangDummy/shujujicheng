package com.credithc.kmsgw.kms;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.fail;

public class AesGcmTest {

    @Test
    public void roundTrip32ByteKey() throws Exception {
        byte[] dek = new byte[32];
        new SecureRandom().nextBytes(dek);
        byte[] iv = new byte[12];
        new SecureRandom().nextBytes(iv);
        byte[] salt = "YOUR_SALT_STRING".getBytes(StandardCharsets.UTF_8);
        byte[] wrapped = AesGcm.encrypt(dek, salt, iv);
        byte[] out = AesGcm.decrypt(dek, wrapped);
        assertArrayEquals(salt, out);
    }

    @Test
    public void rejectBadKeyLength() {
        try {
            AesGcm.decrypt(new byte[64], new byte[40]);
            fail("expected IllegalArgumentException");
        } catch (IllegalArgumentException e) {
            // ok
        } catch (Exception e) {
            fail("expected IllegalArgumentException, got " + e);
        }
    }
}
