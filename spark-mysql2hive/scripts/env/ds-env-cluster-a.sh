# ============================================================
# 小海豚「环境管理」示例 · 集群 A
# 在 DolphinScheduler 中创建 Environment，粘贴下列 export
# 任务脚本只调用 submit-yarn.sh，不再写 --cluster
# ============================================================

# —— 必填 ——
# 本集群 Hadoop 客户端配置（core-site.xml / hdfs-site.xml / yarn-site.xml）
export HADOOP_CONF_DIR=/etc/hadoop/conf.prod-a

# Hive 客户端（hive-site.xml，含 hive.metastore.uris）
export HIVE_CONF_DIR=/etc/hive/conf.prod-a

# —— 常用可选 ——
export YARN_MASTER=yarn
export HIVE_METASTORE_JARS=classpath
export YARN_QUEUE=default

export DRIVER_MEMORY=4g
export EXECUTOR_MEMORY=8g
export EXECUTOR_CORES=4
export NUM_EXECUTORS=8

# 若 Spark 不在 PATH，指定
# export SPARK_HOME=/opt/spark-3.3.4-bin-hadoop3
# export SPARK_SUBMIT=${SPARK_HOME}/bin/spark-submit

# jar 绝对路径（多机路径不一致时建议写死）
# export APP_JAR=/opt/apps/spark-mysql2hive/target/spark-mysql2hive-1.0.0.jar

# 额外 spark conf（注意引号）
# export EXTRA_SPARK_CONFS="--conf spark.sql.warehouse.dir=hdfs://ns-a/user/hive/warehouse"
