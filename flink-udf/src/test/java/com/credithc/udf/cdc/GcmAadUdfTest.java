package com.credithc.udf.cdc;

import com.credithc.udf.crypto.AesGcmDecryptor;
import org.junit.Assert;
import org.junit.Test;

import java.nio.charset.StandardCharsets;

public class GcmAadUdfTest {

    @Test
    public void simpleAadReturnsInput() {
        GcmAadUdf udf = new GcmAadUdf();
        Assert.assertEquals("credithc", udf.eval("credithc"));
        Assert.assertEquals("", udf.eval(null));
    }

    @Test
    public void compositeMatchesDecryptor() {
        GcmAadUdf udf = new GcmAadUdf();
        String s = udf.eval("encv1", "kid-1", "ctx");
        Assert.assertEquals(AesGcmDecryptor.compositeAadString("encv1", "kid-1", "ctx"), s);
        Assert.assertArrayEquals(
                AesGcmDecryptor.compositeAad("encv1", "kid-1", "ctx"),
                s.getBytes(StandardCharsets.UTF_8));
    }
}
