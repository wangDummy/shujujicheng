package com.credithc.udf.crypto;

import org.junit.Assert;
import org.junit.Test;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;

public class AesGcmDecryptorTest {

    private static byte[] b64u(byte[] raw) {
        return Base64.getUrlEncoder().withoutPadding().encode(raw);
    }

    @Test
    public void decryptWithCompositeAad() throws Exception {
        byte[] key = new byte[32];
        Arrays.fill(key, (byte) 7);
        byte[] iv = new byte[12];
        Arrays.fill(iv, (byte) 9);
        byte[] aad = AesGcmDecryptor.compositeAad("encv1", "c5f2bb40-41bd-48d7-9002-60ebfbc83bee", "credithc");
        byte[] plain = "hello-phone-md5".getBytes(StandardCharsets.UTF_8);

        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
        c.updateAAD(aad);
        byte[] body = c.doFinal(plain);

        String envelope = "encv1$"
                + new String(b64u(iv), StandardCharsets.US_ASCII) + "$"
                + new String(b64u(body), StandardCharsets.US_ASCII);

        byte[] out = AesGcmDecryptor.decryptEnvelope(envelope, key, aad);
        Assert.assertArrayEquals(plain, out);
    }

    @Test
    public void decryptWithSimpleAad() throws Exception {
        byte[] key = new byte[16];
        Arrays.fill(key, (byte) 3);
        byte[] iv = new byte[12];
        byte[] aad = "credithc".getBytes(StandardCharsets.UTF_8);
        byte[] plain = "abc".getBytes(StandardCharsets.UTF_8);

        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
        c.updateAAD(aad);
        byte[] body = c.doFinal(plain);

        String envelope = "encv1$"
                + new String(b64u(iv), StandardCharsets.US_ASCII) + "$"
                + new String(b64u(body), StandardCharsets.US_ASCII);

        byte[] out = AesGcmDecryptor.decryptEnvelope(envelope, key, aad);
        Assert.assertArrayEquals(plain, out);
    }

    @Test
    public void compositeAadStringHasNulSeparators() {
        String s = AesGcmDecryptor.compositeAadString("encv1", "kid", "ctx");
        Assert.assertEquals("encv1", s.substring(0, 5));
        Assert.assertEquals("kid", s.substring(6, 9));
        Assert.assertEquals("ctx", s.substring(10, 13));
        Assert.assertEquals((char) 0, s.charAt(5));
        Assert.assertEquals((char) 0, s.charAt(9));
    }
}
