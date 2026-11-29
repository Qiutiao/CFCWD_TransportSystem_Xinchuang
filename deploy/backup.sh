#!/bin/bash
# ============================================================================
# 车务段管理系统 · 每日备份脚本
# 备份内容：人大金仓数据库（sys_dump 逻辑备份）+ 命令附件目录
# 建议 crontab（每天 01:30，早于 02:30 的自动归档）：
#   30 1 * * * /opt/depot-ms/deploy/backup.sh >> /opt/depot-ms/logs/backup.log 2>&1
# ============================================================================
set -euo pipefail

APP_DIR=/opt/depot-ms
BACKUP_DIR="$APP_DIR/backup"
KEEP_DAYS=30

# 数据库连接（按现场修改）
KB_HOST=${KINGBASE_HOST:-127.0.0.1}
KB_PORT=${KINGBASE_PORT:-54321}
KB_DB=${KINGBASE_DB:-depot}
KB_USER=${KINGBASE_USER:-depot}
export KINGBASE_PASSWORD=${KINGBASE_PASSWORD:-请修改为强密码}

# KingbaseES 客户端工具路径（按现场安装路径修改）
KB_BIN=${KB_BIN:-/opt/Kingbase/ES/V8/Server/bin}
DUMP="$KB_BIN/sys_dump"

TS=$(date +%Y%m%d_%H%M%S)
mkdir -p "$BACKUP_DIR"

echo "[$TS] 开始备份"

# 1. 数据库
if [ -x "$DUMP" ]; then
  PGPASSWORD="$KINGBASE_PASSWORD" "$DUMP" \
    -h "$KB_HOST" -p "$KB_PORT" -U "$KB_USER" -d "$KB_DB" \
    -F c -f "$BACKUP_DIR/db_$TS.dump"
  echo "[$TS] 数据库备份完成：db_$TS.dump"
else
  echo "[$TS] 警告：未找到 sys_dump（$DUMP），跳过数据库备份" >&2
fi

# 2. 命令附件
if [ -d "$APP_DIR/data/files" ]; then
  tar -czf "$BACKUP_DIR/files_$TS.tar.gz" -C "$APP_DIR/data" files
  echo "[$TS] 附件备份完成：files_$TS.tar.gz"
fi

# 3. 清理过期备份
find "$BACKUP_DIR" -name 'db_*.dump' -mtime +$KEEP_DAYS -delete
find "$BACKUP_DIR" -name 'files_*.tar.gz' -mtime +$KEEP_DAYS -delete

echo "[$TS] 备份结束，保留最近 $KEEP_DAYS 天"
