#!/bin/bash
# ============================================================================
# 车务段管理系统 · 部署安装脚本（国产 Linux / systemd）
# 用法：以 root 执行   bash install.sh /path/to/depot-ms.jar
# 说明：脚本只做“装”——建用户、建目录、装服务、开端口提示；
#       数据库连接参数请在 /etc/systemd/system/depot-ms.service 中修改后重载。
# ============================================================================
set -euo pipefail

APP_DIR=/opt/depot-ms
SVC_USER=depot
JAR_SRC="${1:-}"

if [ "$(id -u)" != "0" ]; then
  echo "请以 root 执行：sudo bash $0 <depot-ms.jar 路径>" >&2
  exit 1
fi
if [ -z "$JAR_SRC" ] || [ ! -f "$JAR_SRC" ]; then
  echo "未找到 jar 包，请把构建产物 depot-ms.jar 路径作为参数传入" >&2
  exit 1
fi

echo "==> 检查 Java"
for J in /usr/lib/jvm/java-11-openjdk/bin/java /usr/bin/java; do
  if [ -x "$J" ]; then
    echo "    Java: $J  ($($J -version 2>&1 | head -1))"
    break
  fi
done

echo "==> 创建运行用户 $SVC_USER"
id -u "$SVC_USER" >/dev/null 2>&1 || useradd -r -m -s /sbin/nologin "$SVC_USER"

echo "==> 创建目录"
mkdir -p "$APP_DIR"/{data/files,logs,backup}
install -m 0644 "$JAR_SRC" "$APP_DIR/depot-ms.jar"
chown -R "$SVC_USER:$SVC_USER" "$APP_DIR"

echo "==> 安装 systemd 服务"
install -m 0644 "$(dirname "$0")/depot-ms.service" /etc/systemd/system/depot-ms.service
systemctl daemon-reload
systemctl enable depot-ms

echo "==> 提示"
cat <<'TIP'

下一步（必须完成）：
  1. 编辑 /etc/systemd/system/depot-ms.service，修改：
       KINGBASE_HOST / KINGBASE_PORT / KINGBASE_DB
       KINGBASE_USER / KINGBASE_PASSWORD
       JAVA_HOME（若不是 /usr/lib/jvm/java-11-openjdk）
  2. 重载并启动：
       systemctl daemon-reload
       systemctl start depot-ms
       systemctl status depot-ms
  3. 首次启动会自动建表并生成种子数据（34 个测试车站 + 账号），日志见：
       tail -f /opt/depot-ms/logs/depot-ms.log
  4. 开放防火墙端口（按内网网段收紧）：
       firewall-cmd --permanent --add-port=8080/tcp && firewall-cmd --reload
  5. 浏览器访问 http://<服务器IP>:8080
     默认账号 admin / dispatch / s01~s34，初始密码均为 123456，首次登录强制改密

TIP
