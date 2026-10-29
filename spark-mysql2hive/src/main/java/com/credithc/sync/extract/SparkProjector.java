package com.credithc.sync.extract;

import com.credithc.sync.config.ColumnSpec;
import org.apache.spark.sql.Dataset;
import org.apache.spark.sql.Row;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * Runs column expressions on Spark (aes_decrypt / kms_get_key).
 * Never pushed down to MySQL JDBC.
 */
public final class SparkProjector implements Serializable {

    private static final long serialVersionUID = 1L;
    private static final Logger LOG = LoggerFactory.getLogger(SparkProjector.class);

    private SparkProjector() {
    }

    public static Dataset<Row> project(Dataset<Row> df, List<ColumnSpec> specs) {
        if (specs == null || specs.isEmpty()) {
            return df;
        }
        List<String> exprs = new ArrayList<String>();
        for (ColumnSpec sp : specs) {
            exprs.add(sp.selectItem);
        }
        // keep control cols for merge
        exprs.add(MysqlExtractor.COL_OP);
        exprs.add(MysqlExtractor.COL_TS);
        LOG.info("spark project exprs={}", exprs);
        return df.selectExpr(exprs.toArray(new String[0]));
    }
}
