package com.credithc.udf.cdc;

import org.junit.Test;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

public class AesDecryptGcmContextUdfTest {

    @Test
    public void decryptsContextEnvelopeUsingContextAsAad() throws Exception {
        byte[] key = new byte[32];
        byte[] iv = new byte[12];
        byte[] plain = "context-envelope".getBytes(StandardCharsets.UTF_8);
        String context = "eaglejsd";

        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
        cipher.updateAAD(context.getBytes(StandardCharsets.UTF_8));
        byte[] body = cipher.doFinal(plain);
        String envelope = "version$" + b64url(iv) + "$" + context + "$" + b64url(body);

        assertArrayEquals(plain, new AesDecryptGcmContextUdf().eval(envelope, key));
    }

    @Test
    public void emptyFieldsReturnEmptyBytes() {
        AesDecryptGcmContextUdf udf = new AesDecryptGcmContextUdf();
        assertEquals(0, udf.eval(null, new byte[16]).length);
        assertEquals(0, udf.eval("version$random$$cipher", new byte[16]).length);
        assertEquals(0, udf.eval("version$random$context$cipher", null).length);
    }

    private static String b64url(byte[] value) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(value);
    }
}
