#!/usr/bin/env bash
# ============================================================
# Spark on YARN 提交（多集群：靠 DolphinScheduler Environment 变量）
#
# 小海豚为每个 Hive 集群建一个「环境管理」，至少 export：
#   HADOOP_CONF_DIR, HIVE_CONF_DIR
# 可选：
#   YARN_MASTER, HIVE_METASTORE_JARS, SPARK_HOME, SPARK_SUBMIT,
#   YARN_QUEUE, DRIVER_MEMORY, EXECUTOR_MEMORY, EXECUTOR_CORES,
#   NUM_EXECUTORS, APP_JAR, EXTRA_SPARK_CONFS
#
# 用法:
#   ./scripts/submit-yarn.sh sync-job.snapshot.yaml --biz-date 2026-10-11
#   ./scripts/submit-yarn.sh sync-job.snapshot.yaml --biz-date $[yyyy-MM-dd-1]
#   ./scripts/submit-yarn.sh cfg.yaml --backfill-from 2026-10-01 --backfill-to 2026-10-15
# ============================================================
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"

CONFIG="${1:?usage: submit-yarn.sh config.yaml --biz-date yyyy-MM-dd}"
shift || true
EXTRA_ARGS=("$@")

# ---- 必填：该目标 Hive/Hadoop 集群的客户端配置目录 ----
: "${HADOOP_CONF_DIR:?HADOOP_CONF_DIR is required (export it in DS Environment)}"
: "${HIVE_CONF_DIR:=${HADOOP_CONF_DIR}}"

# ---- 可选 ----
: "${YARN_MASTER:=yarn}"
: "${HIVE_METASTORE_JARS:=classpath}"
: "${EXECUTOR_MEMORY:=8g}"
: "${EXECUTOR_CORES:=4}"
: "${NUM_EXECUTORS:=8}"
: "${DRIVER_MEMORY:=4g}"
: "${YARN_QUEUE:=default}"
: "${EXTRA_SPARK_CONFS:=}"
: "${APP_JAR:=${PROJECT_DIR}/target/spark-mysql2hive-1.0.0.jar}"
# MySQL driver: cluster or --jars (not packaged into app jar)
: "${MYSQL_JARS:=}"
# YARN 节点无本地 Spark 时必填：HDFS 上的 Spark 发行 jars
# 例：hdfs://hdfscluster/spark-mysql2hive/spark-jar/*
: "${SPARK_YARN_JARS:=}"
: "${SPARK_YARN_ARCHIVE:=}"
# Hive 元数据客户端 jar：classpath | 逗号分隔 URI | 目录/glob（脚本展开）
# 例：hdfs://hdfscluster/spark-mysql2hive/hive-lib/*
: "${HIVE_METASTORE_JARS:=classpath}"

export HADOOP_CONF_DIR
export HIVE_CONF_DIR
export YARN_CONF_DIR="${YARN_CONF_DIR:-${HADOOP_CONF_DIR}}"

# JAVA_HOME 必须指向真实 JDK（spark-class 用 $JAVA_HOME/bin/java）
if [[ -n "${JAVA_HOME:-}" && ! -x "${JAVA_HOME}/bin/java" ]]; then
  echo "[submit] ERROR: JAVA_HOME=${JAVA_HOME} but ${JAVA_HOME}/bin/java not found" >&2
  echo "[submit] set JAVA_HOME to a real JDK (e.g. export JAVA_HOME=/opt/apps/jdk1.8.0_xxx)" >&2
  exit 1
fi
if [[ -z "${JAVA_HOME:-}" ]] && ! command -v java >/dev/null 2>&1; then
  echo "[submit] ERROR: JAVA_HOME empty and java not on PATH" >&2
  exit 1
fi

if [[ -n "${SPARK_SUBMIT:-}" ]]; then
  SUBMIT="${SPARK_SUBMIT}"
elif [[ -n "${SPARK_HOME:-}" ]]; then
  SUBMIT="${SPARK_HOME}/bin/spark-submit"
else
  SUBMIT="spark-submit"
fi

echo "[submit] HADOOP_CONF_DIR=${HADOOP_CONF_DIR}"
echo "[submit] HIVE_CONF_DIR=${HIVE_CONF_DIR}"
echo "[submit] YARN_MASTER=${YARN_MASTER}"
echo "[submit] APP_JAR=${APP_JAR}"
echo "[submit] JAVA_HOME=${JAVA_HOME:-empty}"
JAVA_BIN=$(command -v java || true)
echo "[submit] java=${JAVA_BIN:-not-on-PATH}"
if [[ -n "${JAVA_HOME:-}" ]]; then
  if [[ -x "${JAVA_HOME}/bin/java" ]]; then
    echo "[submit] JAVA_HOME/bin/java=OK"
  else
    echo "[submit] JAVA_HOME/bin/java=MISSING"
  fi
fi

if [[ -n "${MYSQL_JARS}" ]]; then
  EXTRA_JARS=(--jars "${MYSQL_JARS}")
else
  EXTRA_JARS=()
fi

# Hive jar 列表：支持目录 / glob（本地或 hdfs://.../*）→ 逗号分隔 URI
expand_jar_list() {
  local spec="$1"
  if [[ -z "${spec}" || "${spec}" == "classpath" || "${spec}" == "builtin" || "${spec}" == "maven" ]]; then
    echo "${spec}"
    return 0
  fi
  if [[ "${spec}" == *","* && "${spec}" != *"*"* ]]; then
    echo "${spec}"
    return 0
  fi
  # 本地 glob
  if [[ "${spec}" != hdfs://* && "${spec}" != http* ]]; then
    local out="" f
    for f in ${spec}; do
      if [[ -f "${f}" ]]; then
        out="${out:+${out},}${f}"
      fi
    done
    if [[ -n "${out}" ]]; then
      echo "${out}"
      return 0
    fi
  fi
  # hdfs / 远程 glob：交给 hdfs dfs -ls
  if command -v hdfs >/dev/null 2>&1; then
    local out
    out=$(hdfs dfs -ls "${spec}" 2>/dev/null | awk '/\.jar$/ {print $NF}' | paste -sd, - || true)
    if [[ -n "${out}" ]]; then
      echo "${out}"
      return 0
    fi
  fi
  # 原样交给 Spark（可能已是合法列表）
  echo "${spec}"
}

HIVE_METASTORE_JARS="$(expand_jar_list "${HIVE_METASTORE_JARS}")"
echo "[submit] HIVE_METASTORE_JARS=$(echo "${HIVE_METASTORE_JARS}" | cut -c1-240)..."

# cluster 模式：--files 分发后容器里只有 basename。
# 若 CONFIG 已是 hdfs:// 等 URI，则不走 --files，直接传 URI。
CONFIG_ARG="${CONFIG}"
FILES_ARGS=()
if [[ "${CONFIG}" != hdfs://* && "${CONFIG}" != file://* ]]; then
  CONFIG_BASENAME="$(basename "${CONFIG}")"
  FILES_ARGS=(--files "${CONFIG}")
  CONFIG_ARG="${CONFIG_BASENAME}"
else
  CONFIG_ARG="${CONFIG}"
fi

# shellcheck disable=SC2086
${SUBMIT} \
  --master "${YARN_MASTER}" \
  --deploy-mode cluster \
  --name "mysql2hive-$(basename "${CONFIG}" .yaml)-${YARN_QUEUE}" \
  --class com.credithc.sync.MysqlToHiveJob \
  --driver-memory "${DRIVER_MEMORY}" \
  --executor-memory "${EXECUTOR_MEMORY}" \
  --executor-cores "${EXECUTOR_CORES}" \
  --num-executors "${NUM_EXECUTORS}" \
  --conf spark.yarn.queue="${YARN_QUEUE}" \
  --conf spark.sql.hive.metastore.version=2.3.9 \
  --conf spark.sql.hive.metastore.jars=builtin \
  --conf spark.sql.catalogImplementation=hive \
  --conf spark.sql.adaptive.enabled=true \
  --conf spark.sql.sources.partitionOverwriteMode=dynamic \
  --conf spark.sql.hive.convertMetastoreOrc=false \
  --conf spark.serializer=org.apache.spark.serializer.KryoSerializer \
  --conf spark.yarn.maxAppAttempts=1 \
  ${KMS_GATEWAY_URL:+--conf spark.yarn.appMasterEnv.KMS_GATEWAY_URL="${KMS_GATEWAY_URL}"} \
  ${KMS_GATEWAY_TOKEN:+--conf spark.yarn.appMasterEnv.KMS_GATEWAY_TOKEN="${KMS_GATEWAY_TOKEN}"} \
  ${KMS_CACHE_TTL_SECONDS:+--conf spark.yarn.appMasterEnv.KMS_CACHE_TTL_SECONDS="${KMS_CACHE_TTL_SECONDS}"} \
  ${KMS_GATEWAY_URL:+--conf spark.driverEnv.KMS_GATEWAY_URL="${KMS_GATEWAY_URL}"} \
  ${KMS_GATEWAY_TOKEN:+--conf spark.driverEnv.KMS_GATEWAY_TOKEN="${KMS_GATEWAY_TOKEN}"} \
  ${KMS_GATEWAY_URL:+--conf spark.executorEnv.KMS_GATEWAY_URL="${KMS_GATEWAY_URL}"} \
  ${SPARK_YARN_JARS:+--conf spark.yarn.jars="${SPARK_YARN_JARS}"} \
  ${SPARK_YARN_ARCHIVE:+--conf spark.yarn.archive="${SPARK_YARN_ARCHIVE}"} \
  ${EXTRA_JARS[@]+"${EXTRA_JARS[@]}"} \
  ${EXTRA_SPARK_CONFS} \
  ${FILES_ARGS[@]+"${FILES_ARGS[@]}"} \
  "${APP_JAR}" \
  --config "${CONFIG_ARG}" \
  "${EXTRA_ARGS[@]}"
