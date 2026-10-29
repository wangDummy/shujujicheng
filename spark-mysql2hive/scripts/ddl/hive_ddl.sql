-- ============================================================
-- Hive 3 目标表 / staging 表（与 spark-mysql2hive 代码一致）
-- 目标表：业务列 + dt 分区（无 __op/__ts）
-- staging：业务列 + __op + __ts + dt（框架自动写入控制列）
-- ============================================================

CREATE DATABASE IF NOT EXISTS ods;
USE ods;

-- 示例：ks_check_user 日快照（外表）
CREATE EXTERNAL TABLE IF NOT EXISTS ods.ks_check_user (
  id                  BIGINT    COMMENT '主键ID',
  access_apply_no     STRING    COMMENT '授信申请编号',
  id_card_md5         STRING    COMMENT '身份证号MD5',
  phone_number_md5    STRING    COMMENT '手机号MD5',
  judge_result_state  STRING    COMMENT '判断结果状态',
  judge_result_reason STRING    COMMENT '判断结果原因',
  create_time         TIMESTAMP COMMENT '创建时间',
  extra_info          STRING    COMMENT '扩展信息，JSON格式数据',
  reject_reasons      STRING    COMMENT '拒绝原因',
  reject_type         STRING    COMMENT '拒绝码值',
  id_card             STRING    COMMENT '身份证号',
  phone_rsa_md5       STRING    COMMENT '手机号md5 rsa',
  phone_md5_db        STRING    COMMENT '手机号md5 aes',
  phone_md5_encry     STRING    COMMENT '加密密文',
  phone_md5_query     STRING    COMMENT '辅助查询字段',
  phone_md5_encry_daas STRING   COMMENT 'GCM解密结果'
)
PARTITIONED BY (dt STRING)
STORED AS ORC
LOCATION '/warehouse/ods/ks_check_user'
TBLPROPERTIES (
  'orc.compress' = 'ZSTD',
  'transactional' = 'false'
);

-- staging：业务列与目标表一致 + 控制列（无 __batch_id）
CREATE EXTERNAL TABLE IF NOT EXISTS ods.ks_check_user_stg (
  id BIGINT,
  access_apply_no STRING,
  id_card_md5 STRING,
  phone_number_md5 STRING,
  judge_result_state STRING,
  judge_result_reason STRING,
  create_time TIMESTAMP,
  extra_info STRING,
  reject_reasons STRING,
  reject_type STRING,
  id_card STRING,
  phone_rsa_md5 STRING,
  phone_md5_db STRING,
  phone_md5_encry STRING,
  phone_md5_query STRING,
  phone_md5_encry_daas STRING,
  __op STRING COMMENT 'U/D',
  __ts TIMESTAMP COMMENT 'watermark 事件时间'
)
PARTITIONED BY (dt STRING)
STORED AS ORC
LOCATION '/warehouse/ods/ks_check_user_stg'
TBLPROPERTIES (
  'orc.compress' = 'ZSTD',
  'transactional' = 'false'
);
