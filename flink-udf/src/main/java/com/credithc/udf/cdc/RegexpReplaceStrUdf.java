package com.credithc.udf.cdc;

import org.apache.flink.cdc.common.types.DataTypes;
import org.apache.flink.cdc.common.types.DataType;
import org.apache.flink.cdc.common.udf.UserDefinedFunction;

/**
 * regexp_replace_str(input, regex, replacement) -> STRING.
 *
 * <p>UDF twin of builtin {@code REGEXP_REPLACE} for forks where Janino cannot
 * resolve builtin static calls. Regex is Java syntax
 * (e.g. {@code '-| |\\+86'} matches MySQL {@code '-| |\\+86'}).
 */
public class RegexpReplaceStrUdf implements UserDefinedFunction {

    @Override
    public DataType getReturnType() {
        return DataTypes.STRING();
    }

    public String eval(String input, String regex, String replacement) {
        if (input == null || regex == null) {
            return input;
        }
        String repl = replacement == null ? "" : replacement;
        return input.replaceAll(regex, repl);
    }
}
