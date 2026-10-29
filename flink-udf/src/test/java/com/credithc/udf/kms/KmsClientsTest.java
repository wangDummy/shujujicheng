package com.credithc.udf.kms;

import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;

public class KmsClientsTest {

    @Before
    public void setUp() {
        KmsClients.clearForTests();
    }

    @After
    public void tearDown() {
        KmsClients.clearForTests();
        System.clearProperty("kms.gateway.url");
        System.clearProperty("kms.gateway.token");
    }

    @Test
    public void envPathReturnsSameInstance() {
        System.setProperty("kms.gateway.url", "http://127.0.0.1:1");
        System.setProperty("kms.gateway.token", "t");

        GatewayKeyClient a = KmsClients.get(null, null, 0L);
        GatewayKeyClient b = KmsClients.get("", "  ", 0L);
        GatewayKeyClient c = KmsClients.get(null, null, 0L);

        Assert.assertNotNull(a);
        Assert.assertSame(a, b);
        Assert.assertSame(a, c);
        Assert.assertEquals(1, KmsClients.sizeForTests());
    }

    @Test
    public void explicitUrlPathReturnsSameInstance() {
        GatewayKeyClient a = KmsClients.get("http://kms-a:8080", "tok", 1000L);
        GatewayKeyClient b = KmsClients.get("http://kms-a:8080", "tok", 1000L);
        GatewayKeyClient c = KmsClients.get("http://kms-b:8080", "tok", 1000L);

        Assert.assertSame(a, b);
        Assert.assertNotSame(a, c);
        Assert.assertEquals(2, KmsClients.sizeForTests());
    }

    @Test
    public void envAndExplicitAreSeparateEntries() {
        System.setProperty("kms.gateway.url", "http://127.0.0.1:1");
        GatewayKeyClient envClient = KmsClients.get(null, null, 0L);
        GatewayKeyClient explicit = KmsClients.get("http://kms-a:8080", "tok", 0L);
        Assert.assertNotSame(envClient, explicit);
        Assert.assertEquals(2, KmsClients.sizeForTests());
    }
}
