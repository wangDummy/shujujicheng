package com.credithc.sync.config;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ColumnSpecTest {

    @Test
    public void plainColumn() {
        ColumnSpec c = ColumnSpec.parse("user_id");
        assertEquals("user_id", c.alias);
        assertFalse(c.expression);
        assertEquals(Arrays.asList("user_id"), c.sourceColumns());
    }

    @Test
    public void aliasRename() {
        ColumnSpec c = ColumnSpec.parse("id_card_cipher AS id_card");
        assertEquals("id_card", c.alias);
        assertFalse(c.expression);
        assertEquals(Arrays.asList("id_card_cipher"), c.sourceColumns());
        assertTrue(c.selectItem.contains("id_card_cipher"));
    }

    @Test
    public void sqlExprWithAlias() {
        ColumnSpec c = ColumnSpec.parse(
                "aes_decrypt(concat(unbase64(a), unbase64(b)), kms_get_key(k), 'CBC', 'PKCS') AS phone");
        assertEquals("phone", c.alias);
        assertTrue(c.expression);
        assertTrue(c.sourceColumns().contains("a"));
        assertTrue(c.sourceColumns().contains("b"));
        assertTrue(c.sourceColumns().contains("k"));
        assertFalse(c.sourceColumns().contains("aes_decrypt"));
    }

    @Test
    public void multiLineExpr() {
        String s = "aes_decrypt(\n  concat(\n    unbase64(x)\n  ),\n  kms_get_key(y),\n  'GCM', 'NONE'\n) AS phone";
        ColumnSpec c = ColumnSpec.parse(s);
        assertEquals("phone", c.alias);
        assertTrue(c.expression);
        assertTrue(c.sourceColumns().contains("x"));
        assertTrue(c.sourceColumns().contains("y"));
    }

    @Test
    public void parseAll() {
        List<ColumnSpec> list = ColumnSpec.parseAll(Arrays.asList(
                "user_id",
                "aes_decrypt(a, kms_get_key(b), 'CBC', 'PKCS') AS phone"));
        assertEquals(2, list.size());
        assertEquals("user_id", list.get(0).alias);
        assertEquals("phone", list.get(1).alias);
    }

    @Test(expected = IllegalArgumentException.class)
    public void exprRequiresAlias() {
        ColumnSpec.parse("aes_decrypt(a, b, 'CBC', 'PKCS')");
    }

    @Test
    public void qualifiedNames() {
        ColumnSpec c = ColumnSpec.parse("nvl(t.user_id, 0) AS uid");
        assertEquals(Arrays.asList("user_id"), c.sourceColumns());
    }

    @Test
    public void castTypeNotColumn() {
        ColumnSpec c = ColumnSpec.parse("cast(amount AS decimal(18,2)) AS amt");
        assertEquals(Arrays.asList("amount"), c.sourceColumns());
    }

    @Test
    public void keywordLikeColumnName() {
        ColumnSpec c = ColumnSpec.parse("upper(year) AS year_name");
        assertEquals(Arrays.asList("year"), c.sourceColumns());
    }

    @Test
    public void backtickKeywordColumn() {
        ColumnSpec c = ColumnSpec.parse("kms_get_key(`key`) AS k");
        assertEquals(Arrays.asList("key"), c.sourceColumns());
    }
}
