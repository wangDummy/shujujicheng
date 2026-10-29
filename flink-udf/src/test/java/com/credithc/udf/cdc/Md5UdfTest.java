package com.credithc.udf.cdc;

import org.junit.Assert;
import org.junit.Test;

import java.nio.charset.StandardCharsets;

public class Md5UdfTest {

    @Test
    public void md5HexMatchesKnownVector() {
        Assert.assertEquals("d41d8cd98f00b204e9800998ecf8427e", new Md5Udf().eval(""));
        Assert.assertEquals("900150983cd24fb0d6963f7d28e17f72", new Md5Udf().eval("abc"));
    }

    @Test
    public void nullReturnsNull() {
        Assert.assertNull(new Md5Udf().eval((String) null));
    }

    @Test
    public void bytesOverload() {
        Assert.assertEquals(
                new Md5Udf().eval("abc"),
                new Md5Udf().eval("abc".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    public void concatStrAndRegexpComposeLikeBuiltinFormula() {
        // md5(concat(regexpReplace(phone, '-| |\\+86', ''), salt))
        String phone = "+86-138 0013 8000";
        String salt = "phanybvbljinanix";
        String cleaned = new RegexpReplaceStrUdf().eval(phone, "-| |\\+86", "");
        Assert.assertEquals("13800138000", cleaned);
        String joined = new ConcatStrUdf().eval(cleaned, salt);
        Assert.assertEquals("13800138000" + salt, joined);
        Assert.assertEquals(
                new Md5Udf().eval("13800138000" + salt),
                new Md5Udf().eval(joined));
    }

    @Test
    public void bytesToUtf8ReplacesBrokenCast() {
        byte[] salt = "phanybvbljinanix".getBytes(StandardCharsets.UTF_8);
        Assert.assertEquals("phanybvbljinanix", new BytesToUtf8Udf().eval(salt));
    }
}
