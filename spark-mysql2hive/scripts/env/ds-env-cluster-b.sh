# ============================================================
# 小海豚「环境管理」示例 · 集群 B
# ============================================================

export HADOOP_CONF_DIR=/etc/hadoop/conf.prod-b
export HIVE_CONF_DIR=/etc/hive/conf.prod-b

export YARN_MASTER=yarn
export HIVE_METASTORE_JARS=classpath
export YARN_QUEUE=default

export DRIVER_MEMORY=4g
export EXECUTOR_MEMORY=8g
export EXECUTOR_CORES=4
export NUM_EXECUTORS=8

# export SPARK_HOME=/opt/spark-3.3.4-bin-hadoop3
# export APP_JAR=/opt/apps/spark-mysql2hive/target/spark-mysql2hive-1.0.0.jar
# export EXTRA_SPARK_CONFS="--conf spark.sql.warehouse.dir=hdfs://ns-b/user/hive/warehouse"
