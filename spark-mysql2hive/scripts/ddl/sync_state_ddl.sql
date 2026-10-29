-- ============================================================
-- 同步水位状态表（放在可写的 MySQL 元数据库，与业务库分离）
-- ============================================================
CREATE DATABASE IF NOT EXISTS `meta_sync` DEFAULT CHARACTER SET utf8mb4;
USE `meta_sync`;

CREATE TABLE IF NOT EXISTS `sync_watermark_state` (
  `table_name`      VARCHAR(255)  NOT NULL COMMENT '稳定状态键 state_key（与调度任务名无关）',
  `last_watermark`  DATETIME(3)   NULL     COMMENT '已成功 merge 的水位',
  `last_success_at` DATETIME(3)   NULL     COMMENT '最近成功时间',
  `last_row_count`  BIGINT        NOT NULL DEFAULT 0 COMMENT '最近批次增量行数',
  `last_batch_id`   VARCHAR(64)   NULL,
  `source_ref`      VARCHAR(512)  NULL     COMMENT 'source.table|jdbc_url，漂移检测',
  `target_ref`      VARCHAR(255)  NULL     COMMENT '目标表，漂移检测',
  `created_at`      DATETIME(3)   NOT NULL,
  `updated_at`      DATETIME(3)   NOT NULL,
  PRIMARY KEY (`table_name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='MySQL->Hive 离线同步水位（可选，推荐 HDFS 文件存储）';
