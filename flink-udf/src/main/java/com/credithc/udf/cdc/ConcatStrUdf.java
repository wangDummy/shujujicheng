package com.credithc.udf.cdc;

import org.apache.flink.cdc.common.types.DataTypes;
import org.apache.flink.cdc.common.types.DataType;
import org.apache.flink.cdc.common.udf.UserDefinedFunction;

/**
 * concat_str(a, b, ...) -> concatenation.
 *
 * <p>UDF twin of builtin {@code concat} for forks where Janino cannot resolve
 * builtin static calls. Name is {@code concat_str} to avoid clashing if builtins work.
 */
public class ConcatStrUdf implements UserDefinedFunction {

    @Override
    public DataType getReturnType() {
        return DataTypes.STRING();
    }

    public String eval(String a, String b) {
        return join(a, b);
    }

    public String eval(String a, String b, String c) {
        return join(a, b, c);
    }

    public String eval(String a, String b, String c, String d) {
        return join(a, b, c, d);
    }

    private static String join(String... parts) {
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p != null) {
                sb.append(p);
            }
        }
        return sb.toString();
    }
}
