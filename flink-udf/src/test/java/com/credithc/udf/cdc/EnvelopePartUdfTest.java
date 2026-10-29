package com.credithc.udf.cdc;

import org.junit.Assert;
import org.junit.Test;

public class EnvelopePartUdfTest {

    private final EnvelopePartUdf udf = new EnvelopePartUdf();

    @Test
    public void splitsThreeParts() {
        String env = "encv1$aXY$Y2lwaGVy";
        Assert.assertEquals("encv1", udf.eval(env, 0));
        Assert.assertEquals("aXY", udf.eval(env, 1));
        Assert.assertEquals("Y2lwaGVy", udf.eval(env, 2));
    }

    @Test
    public void outOfRangeOrNullReturnsNull() {
        Assert.assertNull(udf.eval("a$b$c", 3));
        Assert.assertNull(udf.eval("a$b$c", -1));
        Assert.assertNull(udf.eval(null, 0));
        Assert.assertNull(udf.eval("", 0));
        Assert.assertNull(udf.eval("a$b$c", null));
    }

    @Test
    public void emptySegmentsPreserved() {
        Assert.assertEquals("", udf.eval("encv1$$cipher", 1));
        Assert.assertEquals("cipher", udf.eval("encv1$$cipher", 2));
    }
}
