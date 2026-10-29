package com.credithc.sync.config;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Column mapping (DataX style). MySQL selects physical columns only;
 * expressions run in Spark via {@link #selectItem()}.
 *
 * <pre>
 *   user_id
 *   id_card_cipher AS id_card
 *   aes_decrypt(...) AS phone
 *   # or explicit source columns:
 *   {expr: aes_decrypt(...), as: phone, source_columns: [phone_cipher]}
 * </pre>
 */
public final class ColumnSpec implements Serializable {

    private static final long serialVersionUID = 1L;

    private static final Pattern AS_ALIAS =
            Pattern.compile("(?i)\\s+AS\\s+([A-Za-z_][A-Za-z0-9_]*)\\s*$");
    private static final Pattern BARE_COL =
            Pattern.compile("^[A-Za-z_][A-Za-z0-9_]*$");
    private static final Pattern IDENT =
            Pattern.compile("[A-Za-z_][A-Za-z0-9_]*(?:\\.[A-Za-z_][A-Za-z0-9_]*)*");
    /** identifier followed by "(" is a function call */
    private static final Pattern FUNC_CALL =
            Pattern.compile("([A-Za-z_][A-Za-z0-9_]*)\\s*\\(");

    /** true SQL syntax words — never source columns */
    private static final Set<String> SQL_SYNTAX = new LinkedHashSet<String>(Arrays.asList(
            "as", "and", "or", "not", "in", "is", "like", "regexp", "between",
            "when", "then", "else", "end", "case", "null", "true", "false", "distinct",
            "on", "from", "where", "group", "order", "by", "limit", "union", "all"
    ));

    /** type / function names — skipped only when used as type or function */
    private static final Set<String> SQL_WORDS = new LinkedHashSet<String>(Arrays.asList(
            "aes_decrypt", "kms_get_key", "aes_decrypt_local", "aes_decrypt_gcm",
            "aes_decrypt_gcm_aad", "gcm_aad", "gcm_aad_simple",
            "kms_get_key_id", "kms_gcm_aad",
            "unbase64", "unbase64url",
            "translate", "split", "concat", "cast", "substr", "substring", "substring_index",
            "trim", "nvl", "coalesce", "if", "year", "month", "day", "hour", "minute", "second",
            "from_unixtime", "to_date", "to_timestamp", "date_format", "from_utc_timestamp",
            "lower", "upper", "md5", "sha", "sha2", "hex", "unhex", "abs", "round",
            "json_extract", "get_json_object", "regexp_extract", "replace", "length",
            "lpad", "rpad", "decimal", "varchar", "char", "string", "int", "integer",
            "bigint", "smallint", "tinyint", "double", "float", "real", "boolean", "bool",
            "date", "timestamp", "datetime", "binary", "void", "array", "map", "struct",
            "unsigned", "signed", "time", "dec", "numeric", "blob", "text", "mediumint",
            "varbinary", "enum", "set", "json", "interval"
    ));

    public final String selectItem;
    public final String alias;
    public final boolean expression;
    private final List<String> sourceColumns;

    private ColumnSpec(String selectItem, String alias, boolean expression, List<String> sourceColumns) {
        this.selectItem = selectItem;
        this.alias = alias;
        this.expression = expression;
        this.sourceColumns = sourceColumns;
    }

    public List<String> sourceColumns() {
        return sourceColumns;
    }

    /** Map form: {expr|column, as, source_columns} */
    public static ColumnSpec parseMap(Map<String, Object> m) {
        String alias = str(m.get("as"));
        String expr = str(m.get("expr"));
        String col = str(m.get("column"));
        if (expr == null && col == null) {
            throw new IllegalArgumentException("column spec map needs expr or column");
        }
        List<String> explicit = null;
        Object sc = m.get("source_columns");
        if (sc instanceof List) {
            explicit = new ArrayList<String>();
            for (Object o : (List<?>) sc) {
                if (o != null) {
                    explicit.add(String.valueOf(o).trim());
                }
            }
        }
        if (expr != null) {
            if (alias == null || alias.isEmpty()) {
                throw new IllegalArgumentException("expr column requires as alias");
            }
            List<String> src = explicit != null ? explicit : extractSourceColumns(expr);
            return new ColumnSpec(expr + " AS " + alias, alias, true, src);
        }
        // column [AS alias]
        if (alias == null || alias.isEmpty()) {
            return new ColumnSpec(col + " AS " + col, col, false,
                    Collections.singletonList(col));
        }
        return new ColumnSpec(col + " AS " + alias, alias, false,
                Collections.singletonList(col));
    }

    public static ColumnSpec parse(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            throw new IllegalArgumentException("empty column spec");
        }
        String s = raw.trim();
        while (s.endsWith(",")) {
            s = s.substring(0, s.length() - 1).trim();
        }
        Matcher m = AS_ALIAS.matcher(s);
        String alias = null;
        String exprPart = s;
        if (m.find()) {
            alias = m.group(1);
            exprPart = s.substring(0, m.start()).trim();
        }
        boolean isExpr = !BARE_COL.matcher(exprPart).matches();
        if (alias == null) {
            if (isExpr) {
                throw new IllegalArgumentException("expression column must use AS alias: " + s);
            }
            alias = exprPart;
        }
        String selectItem;
        List<String> src;
        if (!isExpr) {
            selectItem = exprPart + " AS " + alias;
            src = Collections.singletonList(exprPart);
        } else {
            selectItem = s;
            src = extractSourceColumns(exprPart);
            if (src.isEmpty()) {
                throw new IllegalArgumentException(
                        "cannot detect source columns in expr (use map form + source_columns): " + s);
            }
        }
        return new ColumnSpec(selectItem, alias, isExpr, src);
    }

    static List<String> extractSourceColumns(String expr) {
        String noStr = expr
                .replaceAll("'([^']|'')*'", " ")
                .replaceAll("\"[^\"]*\"", " ")
                .replaceAll("`([^`]+)`", "$1");
        Set<String> funcs = new LinkedHashSet<String>();
        Matcher fm = FUNC_CALL.matcher(noStr);
        while (fm.find()) {
            funcs.add(fm.group(1).toLowerCase(Locale.ROOT));
        }
        // CAST(x AS type) — drop the type token after AS
        String noCastType = noStr.replaceAll("(?i)\\bAS\\s+[A-Za-z_][A-Za-z0-9_]*", " ");
        Set<String> out = new LinkedHashSet<String>();
        Matcher m = IDENT.matcher(noCastType);
        while (m.find()) {
            String id = m.group();
            // t.col / db.t.col -> last segment
            if (id.indexOf('.') >= 0) {
                id = id.substring(id.lastIndexOf('.') + 1);
            }
            String low = id.toLowerCase(Locale.ROOT);
            if (SQL_SYNTAX.contains(low) || funcs.contains(low)) {
                continue;
            }
            // type-ish names only skipped if unused as bare column: keep unless CAST type (already stripped)
            if (SQL_WORDS.contains(low) && !isLikelyColumnName(noCastType, id)) {
                continue;
            }
            out.add(id);
        }
        out.removeIf(s -> s == null || s.isEmpty());
        return new ArrayList<String>(out);
    }

    /** If identifier appears not as function/type, treat as column (e.g. year, time). */
    private static boolean isLikelyColumnName(String expr, String id) {
        Pattern p = Pattern.compile("(?<![A-Za-z0-9_])" + Pattern.quote(id) + "(?![A-Za-z0-9_\\s]*\\()");
        return p.matcher(expr).find();
    }

    public static List<ColumnSpec> parseAll(List<?> rawList) {
        List<ColumnSpec> out = new ArrayList<ColumnSpec>();
        if (rawList == null) {
            return out;
        }
        for (Object o : rawList) {
            if (o instanceof Map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> m = (Map<String, Object>) o;
                out.add(parseMap(m));
            } else {
                out.add(parse(String.valueOf(o)));
            }
        }
        return out;
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(o).trim();
    }

    @Override
    public String toString() {
        return "ColumnSpec{" + selectItem + ", alias=" + alias + ", expr=" + expression
                + ", src=" + sourceColumns + "}";
    }
}
