# 车务段运输管理系统 · 交接说明（handoff）

> 交接日期：2026-11-27
> 当前版本：v1.0.0
> 详细代码说明：[docs/维护说明.md](docs/维护说明.md)
> 架构设计：[docs/设计概要.md](docs/设计概要.md)
> 使用/部署手册：[README.md](README.md)

---

## 1. 当前状态（一句话）

**功能开发、接口冒烟与浏览器验证已完成，可交付单 jar 与部署脚本；演示服务已停止，本地开发数据保留在 `data/`，等待现场部署或下一轮修改。**

- 可交付构建：`target/depot-ms.jar`（约 42MB）
- 后端：Spring Boot 2.7.18，Java 8 字节码
- 前端：Vue 3.4 + Element Plus 2.7，全部本地静态资源，无构建步骤
- 数据库：开发 H2 / 生产人大金仓 KingbaseES
- 当前模板版本：报表模板 v6
- 冒烟测试：`scripts/smoke-api.sh`，89 项（凌晨 0–6 点自动跳过 1 项，通常 88 通过）
- 演示数据脚本：`scripts/demo-data.sh`（10 项检查）

---

## 2. 交付物清单

| 路径 | 内容 |
|---|---|
| `target/depot-ms.jar` | 可运行单 jar（内嵌 Tomcat） |
| `src/` | 全部源码（后端 + 前端静态资源） |
| `deploy/` | `kingbase-init.sql`、`install.sh`、`depot-ms.service`、`backup.sh`、信创自查报告 |
| `scripts/` | 模板生成、API 冒烟、演示数据 |
| `README.md` | 功能、技术栈、部署、维护、模板、接口说明 |
| `docs/维护说明.md` | 逐文件/逐模块代码职责、数据流、维护任务、已知问题 |
| `docs/设计概要.md` | 背景、约束、角色、架构、模块、数据模型、设计取舍 |
| `handoff.md` | 本文件 |
| `data/` | 本地开发数据（H2 文件、演示附件）；**不随交付物交付**，生产从空库初始化 |

> 交付包只包含构建产物、源码、脚本与文档，**不包含 `data/`（开发库与历史归档）、`logs/`、`tools/`**；交付版本从空库启动，不带任何历史归档数据。

> 建议：交付后立即把源码纳入 Git（当前目录不是 git 仓库），打 tag `v1.0.0`，后续改动走分支/评审。

---

## 3. 快速启动

### 3.1 本地开发（H2）

```bash
cd CFCWD_TransportSystem_Xinchuang
mvn clean package -DskipTests
java -jar target/depot-ms.jar
# http://127.0.0.1:8080
```

账号（全新库种子）：

- `admin / 123456`（唯一段管理员）
- `dispatch / 123456`（调度）
- `s01` ~ `s34 / 123456`（34 个测试车站）

首次启动会自动建表、写入 34 站与账号、默认模板；**服务端口先起来，初始化稍后完成**，脚本/监控请等日志出现“已预置账号”。

### 3.2 生产（国产 Linux + 金仓）

```bash
# 1) 金仓建库（或让程序自动初始化）
ksql -U <user> -d <db> -f deploy/kingbase-init.sql

# 2) 安装
sudo bash deploy/install.sh /path/to/depot-ms.jar

# 3) 修改 systemd 中的 KINGBASE_* / JAVA_HOME / 时区
sudo vi /etc/systemd/system/depot-ms.service
sudo systemctl daemon-reload
sudo systemctl enable --now depot-ms

# 4) 防火墙放行 8080（按内网网段收紧）
```

生产启动参数：`--spring.profiles.active=prod`；连接参数见 `application-prod.yml` 或 systemd 环境变量；时区必须为 `Asia/Shanghai`（影响班次/定时任务）。

---

## 4. 已完成功能

### 4.1 报表

- 车站运输数据日报表：一班/二班两套模板；运输情况（到达/发出，动态行）、结存（结存/欠出车）、作业车分布、未兑现原因、承认车与装卸、欠配车情况、装车地点。
- 填报/修改：所有角色 T-1 ~ T+1；车站仅本站；管理员/调度可任意车站；覆盖式保存。
- 查询：在线（近 1 年）/归档；按日期区间、车站、班次；车站只能查本站。
- 删除：管理员任意；车站本站当班/次日（0–6 点含前一日）；调度不可删；归档不可删。
- 导出：单条 Excel、区间明细/汇总 Excel（双 sheet、两级表头、文本换行）。
- 归档：每日 02:30 自动 + 管理员手动；**归档数据永久保留**（方案 A，2026-11-29 修复 P0，见第 8 节）。
- 报表变更字段：`report.changed_keys` 记录本次修改字段，供汇总页来源弹窗高亮。

### 4.2 汇总

- 汇总运输统计：各站为行、按模板区块渲染；查看/修改/按日显示。
- 修改 = 直接编辑各站行；底部「全段合计」只读、实时重算；提交逐站写回 `report` 表。
- 按日显示 = 一班报表在上、二班报表在下；修改按钮显示但置灰。
- 浅黄变更提示：轮询两班次，最多显示 3 条（缓冲 30 条），关闭补位；来源标签同步变黄；提示跨页面保留。
- 来源弹窗：只高亮本次变更字段（深蓝底/浅黄字）；首次上报无旧版本不高亮。
- 汇总查询：区间/班次、来源站、查看/导出。
- 汇总自动保存：06:00 保存前一日夜班、18:00 保存当日白班到 `report_summary`（`系统自动`）；无数据跳过；管理端可手动补存。
- 账号：非管理员可删除；禁止新增/提升管理员；管理员账号受保护。

### 4.3 命令

- 上传：多附件（最多 20，单文件 ≤100MB，任意格式），选择性下发车站。
- 车站：登录待签弹窗/红点；下载附件；手填签收人签收（无备注，不设时限）。
- 调度/管理员：签收清单、导出。
- 附件隔离：车站只能下载下发本站的附件。

### 4.4 管理与安全

- 账号/车站/模板与设置/审计日志。
- PBKDF2-SHA256 口令；Session 12h；非 GET 自定义头（简易 CSRF）；操作审计。
- 所有静态资源本地化，运行期无外链。

---

## 5. 代码入口地图

| 需求 | 先看这里 |
|---|---|
| 启动/定时任务 | `DepotApplication`、`SummaryAutoSaveJob`、`ArchiveJob` |
| 建表/种子/升级 | `db/SchemaInit`、`resources/dbinit/schema.sql` |
| 登录/权限 | `security/LoginController`、`security/AuthInterceptor`、`security/PasswordUtil` |
| 车站报表 | `report/ReportController`、`report/ReportService`、`report/ExcelExportService` |
| 汇总 | `report/SummaryController`、`report/SummaryService`、`report/SummaryAutoSaveJob` |
| 命令 | `command/CommandController`、`command/CommandService` |
| 管理端 | `admin/AdminController` |
| 报表模板 | `resources/dbinit/report-template.json`、`scripts/gen-template.js` |
| 前端入口 | `static/index.html`、`static/js/app.js` |
| 报表/汇总页面 | `static/js/pages/report.js` |
| 命令页面 | `static/js/pages/command.js` |
| 管理页面 | `static/js/pages/admin.js` |
| 样式 | `static/css/app.css` |
| 部署 | `deploy/*` |

更细的逐文件说明见 `docs/维护说明.md` 第 2 节。

---

## 6. 数据库与升级

- 生产表清单：`sys_station`、`sys_user`、`sys_config`、`report`、`report_archive`、`report_summary`、`command`、`command_file`、`command_receipt`、`sys_log`。
- 初始化：首次启动自动建表/种子；也可先执行 `deploy/kingbase-init.sql`。
- 升级：替换 jar → 重启；`SchemaInit` 自动：
  - 补 `command_file`、`report_summary` 表；
  - 补 `report.changed_keys`、`report_archive.changed_keys` 列；
  - 模板 v5→v6 定点升级（仅改欠出车列名）。
- **升级前必须备份数据库与附件目录**。
- 生产不要拷贝开发 `data/`（H2 文件）；生产附件在 `UPLOAD_DIR`。

---

## 7. 定时任务与运维

| 时间 | 任务 | 说明 |
|---|---|---|
| 01:30（建议） | `deploy/backup.sh` | DB dump + 附件 tar，保留 30 天 |
| 02:30 | 归档 | 迁移 365 天前在线报表；归档永久保留 |
| 06:00 | 汇总自动保存 | 保存前一日 NIGHT 汇总 |
| 18:00 | 汇总自动保存 | 保存当日 DAY 汇总 |

- 日志：`LOG_DIR/depot-ms.log`（90 天滚动）；systemd stdout/stderr 兜底。
- 手动补存汇总：`POST /api/admin/summary-auto-save` body `{"date":"YYYY-MM-DD","shift":"DAY|NIGHT"}`（管理员）。
- 手动归档：管理端「模板与设置」→ 立即归档，或 `POST /api/admin/archive-run`。

---

## 8. 已知问题与风险（交接必读）

1. **【已修复·2026-11-29】归档曾会清空历史归档数据（原 P0）**
   原实现 `ArchiveService.runArchive()` 在迁移前执行 `DELETE FROM report_archive WHERE report_date < cutoff`，而新迁入记录日期必然早于 cutoff，导致每次归档把上次归档的数据再删掉。
   现已按方案 A 修复：**删除该清理语句，归档数据永久保留**；迁移改为 `NOT EXISTS` 跳过已归档记录，保证可重复执行；同时归档时补拷 `changed_keys`。已补归档回归验证（两次归档后历史批次仍完整）。
   **本次交付不包含任何历史归档数据**：交付物不含 `data/`，生产从空库初始化。
2. **历史手工汇总代码仍在**：`POST /api/summary`、`SummaryService.save()`、`view/query` 的 `manual/manualData` 字段是历史能力；汇总页前端已不使用 `report_summary` 展示数据。勿把两套逻辑混用。
3. **停用/删除账号不踢出已登录会话**：Session 仅登录时校验；如需立即生效，增加会话版本号或每请求查库。
4. **自动保存依赖服务在线**：06:00/18:00 停机不会补跑；用管理端手动接口补存。
5. **首次上报不高亮**：`changed_keys` 只在有旧版本时记录差异；首次上报 `[]`，来源弹窗不高亮。
6. **`install.sh` 文案过期**：仍写“首次登录强制改密”，实际种子账号不强制；管理员新建/重置账号才强制。
7. **H2 驱动仍在生产包**：如信创审查要求可剔除（约 2.5MB）。
8. **客户端锁定 Win7 + Chrome 109**：新增前端代码避免 Chrome 110+ 特性；不要引入 npm/CDN。
9. **无登录失败锁定/空闲超时**：按现场安全要求决定是否补。
10. **单实例设计**：定时任务无分布式锁，多实例部署会重复执行。

更完整说明见 `docs/维护说明.md` 第 11 节。

---

## 9. 测试与验证

```bash
# 1) 全新数据库 + 启动服务
mvn clean package -DskipTests
java -jar target/depot-ms.jar

# 2) 等待日志出现“已预置账号”后再跑（否则会因表未建好失败）
bash scripts/smoke-api.sh      # 89 项，凌晨跳过 1 项

# 3) 生成演示数据（全新库）
bash scripts/demo-data.sh
```

- 冒烟覆盖：登录/改密、模板 v6、T±1、覆盖保存、多附件命令、签收、汇总视图/查询/导出、权限隔离、删除规则、账号删除/禁止新增管理员、变更字段、汇总自动保存。
- 前端手工清单：登录页、菜单权限、报表填写/修改/删除、汇总编辑各站行、按日显示、来源高亮、提示 3 条上限、命令上传/签收/下载。

---

## 10. 上线检查清单

- [ ] 金仓库已建、连接参数已改、`prod` profile 已启用、时区 `Asia/Shanghai`
- [ ] 已执行 `deploy/kingbase-init.sql` 或确认自动建表成功
- [ ] 已修改 `admin` 初始密码；34 个测试车站改为真实站名/站码
- [ ] 为每个车站建账号并绑定车站；调度账号已建
- [ ] 报表模板已按段里现用表核对（管理端「模板与设置」）
- [ ] 归档保留策略已确认：历史归档永久保留（方案 A，P0 已修复）
- [ ] `deploy/backup.sh` 已加入 crontab（01:30），并做过一次恢复演练
- [ ] 防火墙只放行内网访问 8080；会话 12h/口令策略符合现场要求
- [ ] 浏览器 Chrome 109 实测登录/填表/导出/签收
- [ ] 附件目录磁盘容量与备份策略确认
- [ ] 已把源码纳入版本管理并打 tag

---

## 11. 交接备注

- 当前本地演示服务**已停止**，8080 端口空闲；`data/h2db.mv.db` 与演示附件保留，启动服务即可继续使用。
- 构建产物 `target/depot-ms.jar` 为最新代码（含汇总自动保存、变更高亮、账号删除等）。
- 后续修改建议：
  1. 先读 `docs/维护说明.md` 第 2、3、4 节定位文件；
  2. 报表字段优先改模板（管理端或 `gen-template.js`），不要改库表；
  3. 前端改完需重新 `mvn package`（静态资源在 jar 内），清缓存/强刷；
  4. 改后端 SQL 必须同时验证 H2 与金仓（标准 SQL，避免方言）；
  5. 每次改动后跑 `smoke-api.sh` + 关键页面手测。
- 信创符合性：见 `deploy/信创符合性自查报告.md`；已知缺口（客户端 Win7/Chrome109、无国密、内嵌 Tomcat、部分依赖版本偏旧等）需按现场审查要求决定整改范围。

---

## 12. 联系与责任（现场填写）

| 角色 | 姓名 | 联系方式 | 备注 |
|---|---|---|---|
| 业务负责人 |  |  |  |
| 系统管理员 |  |  |  |
| 开发维护 |  |  |  |
| 数据库管理员 |  |  |  |
| 部署/运维 |  |  |  |
