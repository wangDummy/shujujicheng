package com.credithc.udf.cdc;

import org.apache.flink.cdc.common.types.DataTypes;
import org.apache.flink.cdc.common.types.DataType;
import org.apache.flink.cdc.common.udf.UserDefinedFunction;

/**
 * gcm_aad_simple(aad) -> whole UTF-8 string as AAD.
 *
 * <p>Separate class from {@link GcmAadUdf} so both can be registered
 * (Janino parameter {@code __instanceOf...} must be unique per class name).
 */
public class GcmAadSimpleUdf implements UserDefinedFunction {

    @Override
    public DataType getReturnType() {
        return DataTypes.STRING();
    }

    public String eval(String aad) {
        return aad == null ? "" : aad;
    }
}
