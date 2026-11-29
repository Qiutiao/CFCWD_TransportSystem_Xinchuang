-- ============================================================================
-- 车务段管理系统 · 人大金仓 KingbaseES 初始化脚本
-- ----------------------------------------------------------------------------
-- 使用场景（二选一）：
--   A. 推荐：不执行本脚本，直接启动程序，由程序自动建表并写入种子数据
--      （application-prod.yml 中 app.auto-init-schema 默认为 true）
--   B. 由 DBA 预先建表：执行本脚本，然后把 app.auto-init-schema 设为 false
--      注意：设为 false 后程序不会再写入 34 个测试车站与账号种子数据，
--            需由 DBA 自行初始化数据，或先让程序自动初始化一次再改配置。
--
-- 说明：本脚本为 BIGSERIAL 版本（KingbaseES V8 与 PostgreSQL 均支持）；
--       程序内置的 dbinit/schema.sql 使用 IDENTITY 语法，
--       若现场 KingbaseES 版本不支持 IDENTITY，请改用本脚本建表。
-- ============================================================================

-- ---------- 1. 建库与用户（用 system 或 dba 账号执行；按现场命名规范修改） ----------
-- CREATE USER depot WITH PASSWORD '请修改为强密码';
-- CREATE DATABASE depot OWNER depot ENCODING 'UTF8';
-- \c depot

-- ---------- 2. 数据表 ----------

CREATE TABLE sys_station (
  id       BIGSERIAL PRIMARY KEY,
  code     VARCHAR(32)  NOT NULL,
  name     VARCHAR(64)  NOT NULL,
  sort_no  INT          DEFAULT 0,
  enabled  INT          DEFAULT 1,
  CONSTRAINT uq_station_code UNIQUE (code)
);
COMMENT ON TABLE sys_station IS '车站字典';
COMMENT ON COLUMN sys_station.code IS '车站代码（同时用于生成车站账号名，小写）';

CREATE TABLE sys_user (
  id            BIGSERIAL PRIMARY KEY,
  username      VARCHAR(32)  NOT NULL,
  password_hash VARCHAR(512) NOT NULL,
  real_name     VARCHAR(64),
  role          VARCHAR(16)  NOT NULL,
  station_id    BIGINT,
  enabled       INT          DEFAULT 1,
  must_change   INT          DEFAULT 0,
  create_time   TIMESTAMP    DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT uq_user_name UNIQUE (username)
);
COMMENT ON TABLE sys_user IS '用户（角色：ADMIN 段管理员 / DISPATCH 调度 / STATION 车站）';
COMMENT ON COLUMN sys_user.password_hash IS 'PBKDF2-SHA256 哈希，格式 pbkdf2-sha256$迭代$盐$哈希';
COMMENT ON COLUMN sys_user.must_change IS '1=首次登录或被重置密码后必须修改密码';

CREATE TABLE sys_config (
  cfg_key     VARCHAR(64) PRIMARY KEY,
  cfg_value   TEXT,
  updater     VARCHAR(32),
  update_time TIMESTAMP
);
COMMENT ON TABLE sys_config IS '系统配置：report.template（报表字段模板 JSON）/ archive.visibleToStation / report.lockAfterShift / report.lockGraceHours';

CREATE TABLE report (
  id          BIGSERIAL PRIMARY KEY,
  station_id  BIGINT       NOT NULL,
  report_date DATE         NOT NULL,
  shift       VARCHAR(8)   NOT NULL,
  report_data TEXT,
  changed_keys TEXT,
  update_by   VARCHAR(32),
  create_time TIMESTAMP    DEFAULT CURRENT_TIMESTAMP,
  update_time TIMESTAMP,
  CONSTRAINT uq_report UNIQUE (station_id, report_date, shift)
);
COMMENT ON TABLE report IS '现在车报表（在线，保留约 1 年）';
COMMENT ON COLUMN report.shift IS 'DAY=白班(06:00-18:00) / NIGHT=夜班(18:00-次日06:00，归属开始日)';
COMMENT ON COLUMN report.report_data IS '报表数值 JSON，字段含义由 sys_config.report.template 定义';
CREATE INDEX idx_report_date ON report (report_date);

CREATE TABLE report_archive (
  id           BIGSERIAL PRIMARY KEY,
  station_id   BIGINT       NOT NULL,
  report_date  DATE         NOT NULL,
  shift        VARCHAR(8)   NOT NULL,
  report_data  TEXT,
  changed_keys TEXT,
  update_by    VARCHAR(32),
  create_time  TIMESTAMP,
  update_time  TIMESTAMP,
  archive_time TIMESTAMP    DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT uq_report_arch UNIQUE (station_id, report_date, shift)
);
COMMENT ON TABLE report_archive IS '现在车报表归档（报表日期早于今天-365天，整行迁移，不做快照）';
CREATE INDEX idx_report_arch_date ON report_archive (report_date);

-- 全段汇总报表（与各站报表分离，独立统计/独立查询池）
CREATE TABLE report_summary (
  id          BIGSERIAL PRIMARY KEY,
  report_date DATE       NOT NULL,
  shift       VARCHAR(8) NOT NULL,
  report_data TEXT,
  update_by   VARCHAR(32),
  update_time TIMESTAMP,
  CONSTRAINT uq_summary UNIQUE (report_date, shift)
);
COMMENT ON TABLE report_summary IS '全段汇总报表（默认按各站数据自动汇总，可手工调整；车站账号不可访问）';
CREATE INDEX idx_summary_date ON report_summary (report_date);

CREATE TABLE command (
  id          BIGSERIAL PRIMARY KEY,
  title       VARCHAR(200) NOT NULL,
  doc_no      VARCHAR(100),
  source_unit VARCHAR(100),
  cmd_date    DATE,
  file_name   VARCHAR(500),
  stored_path VARCHAR(500),
  file_size   BIGINT,
  remark      VARCHAR(500),
  upload_by   VARCHAR(32),
  upload_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
COMMENT ON TABLE command IS '上级调度命令';
COMMENT ON COLUMN command.stored_path IS '相对附件根目录（app.upload-dir）的路径，形如 202611/uuid.pdf';
COMMENT ON COLUMN command.file_name IS '附件摘要（首个文件名 + 等N个），明细见 command_file';

CREATE TABLE command_file (
  id          BIGSERIAL PRIMARY KEY,
  command_id  BIGINT       NOT NULL,
  file_name   VARCHAR(255) NOT NULL,
  stored_path VARCHAR(500) NOT NULL,
  file_size   BIGINT,
  sort_no     INT DEFAULT 0
);
COMMENT ON TABLE command_file IS '命令附件（一条命令可多个文件，任意格式）';
CREATE INDEX idx_cmdfile_cmd ON command_file (command_id);

CREATE TABLE command_receipt (
  id         BIGSERIAL PRIMARY KEY,
  command_id BIGINT      NOT NULL,
  station_id BIGINT      NOT NULL,
  sign_user  VARCHAR(32),
  sign_time  TIMESTAMP,
  remark     VARCHAR(200),
  CONSTRAINT uq_receipt UNIQUE (command_id, station_id)
);
COMMENT ON TABLE command_receipt IS '命令签收记录；下发时预生成 sign_time 为空的行，签收后回填';
CREATE INDEX idx_receipt_cmd ON command_receipt (command_id);

CREATE TABLE sys_log (
  id       BIGSERIAL PRIMARY KEY,
  op_time  TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  username VARCHAR(32),
  action   VARCHAR(64),
  detail   VARCHAR(1000),
  ip       VARCHAR(64)
);
COMMENT ON TABLE sys_log IS '操作审计日志';
CREATE INDEX idx_log_time ON sys_log (op_time);

-- ---------- 3. 权限（按现场账号体系调整） ----------
-- GRANT ALL PRIVILEGES ON ALL TABLES IN SCHEMA public TO depot;
-- GRANT ALL PRIVILEGES ON ALL SEQUENCES IN SCHEMA public TO depot;
