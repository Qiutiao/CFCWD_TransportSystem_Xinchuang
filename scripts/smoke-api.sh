#!/bin/bash
# API 冒烟测试（开发环境 http://127.0.0.1:8080）
# 注意：Git Bash 向原生进程传参会转 GBK，因此含中文的请求体一律写入临时文件后用 --data-binary / -F name=<file 发送
BASE=http://127.0.0.1:8080
J1=/tmp/admin.jar; J2=/tmp/s01.jar; J3=/tmp/dispatch.jar; J4=/tmp/s03.jar
BODY=/tmp/_body.json; TXT=/tmp/_txt.txt
rm -f $J1 $J2 $J3 $J4
H='-H Content-Type:application/json -H X-Requested-With:XMLHttpRequest'
PASS=0; FAIL=0
ck() {
  if eval "$2"; then PASS=$((PASS+1)); echo "PASS  $1"; else FAIL=$((FAIL+1)); echo "FAIL  $1"; fi
}
jpost() { # jpost <jar> <url> <json字符串>
  printf '%s' "$3" > $BODY
  curl -s -b "$1" -c "$1" $H --data-binary @$BODY "$2"
}

echo "== 1 admin 登录（首次登录不强制改密） =="
R=$(jpost $J1 $BASE/api/auth/login '{"username":"admin","password":"123456"}')
ck "admin登录" 'echo $R | grep -q "\"ok\":true"'
ck "首登不强制改密" 'echo $R | grep -q "\"mustChange\":false"'

echo "== 2 首次登录后业务接口可直接访问 =="
R=$(curl -s -b $J1 $H "$BASE/api/reports?from=2026-01-01&to=2026-01-02")
ck "业务接口可直接访问" 'echo $R | grep -q "\"ok\":true"'
R=$(curl -s -b $J1 $H $BASE/api/meta/app)
ck "引导接口可访问" 'echo $R | grep -q "\"ok\":true"'

echo "== 3 admin 改密并拉取引导数据 =="
R=$(jpost $J1 $BASE/api/auth/change-password '{"oldPassword":"123456","newPassword":"Admin@2026"}')
ck "改密成功" 'echo $R | grep -q "\"ok\":true"'
R=$(curl -s -b $J1 $H $BASE/api/meta/app)
ck "改密后可访问" 'echo $R | grep -q "\"ok\":true"'
ck "34个车站" '[ $(echo $R | grep -o "\"code\":\"S[0-9][0-9]\"" | wc -l) -eq 34 ]'
ck "模板为日报表v6" 'echo $R | grep -q "车站运输数据日报表" && echo $R | grep -q "\"version\":6"'
ck "欠出车文本列为原因" 'echo $R | grep -q "\"label\":\"原因\""'
ck "模板含一班/二班" 'echo $R | grep -q "shifts" && echo $R | grep -q "次日 6:00 结存"'
ck "已删除到达/发出计划" '! echo $R | grep -q "到达计划" && ! echo $R | grep -q "发出计划"'
ck "到达/发出为独立子表" 'echo $R | grep -q "\"label\":\"到达\"" && echo $R | grep -q "\"label\":\"发出\""'
ck "一班无落空车与入关" '! echo $R | grep -q "落空车与入关"'
ck "含作业车分布(文本)" 'echo $R | grep -q "作业车分布"'
ck "含欠配车情况" 'echo $R | grep -q "欠配车情况" && echo $R | grep -q "欠配车合计数"'
ck "含点后承认车" 'echo $R | grep -q "点后承认车"'
ck "文本为本班计划未兑现原因" 'echo $R | grep -q "本班计划未兑现原因"'
ORDER=$(echo $R | grep -o '作业车分布\|本班计划未兑现原因' | head -2 | tr '\n' '|')
ck "未兑现原因在作业车分布之后" '[ "$ORDER" = "作业车分布|本班计划未兑现原因|" ]'

echo "== 4 s01 / dispatch 登录并改密 =="
R=$(jpost $J2 $BASE/api/auth/login '{"username":"s01","password":"123456"}')
ck "s01登录" 'echo $R | grep -q "\"ok\":true"'
R=$(jpost $J2 $BASE/api/auth/change-password '{"oldPassword":"123456","newPassword":"Station@01"}')
ck "s01改密" 'echo $R | grep -q "\"ok\":true"'
R=$(jpost $J3 $BASE/api/auth/login '{"username":"dispatch","password":"123456"}')
ck "dispatch登录" 'echo $R | grep -q "\"ok\":true"'
R=$(jpost $J3 $BASE/api/auth/change-password '{"oldPassword":"123456","newPassword":"Dispatch@26"}')
ck "dispatch改密" 'echo $R | grep -q "\"ok\":true"'

echo "== 5 s01 录入今天夜班报表（含动态行 _rows=3）=="
TODAY=$(date +%F)
DATA='{"_rows_arrive":3,"_rows_depart":2,"sdc1":"K101","sdk1":"19:10","sds1":12,"sdp1":"C12煤炭","sdc2":"K103","sdk2":"21:00","sds2":8,"sdp2":"P8","sdc3":"K105","sdk3":"22:30","sds3":5,"sdp3":"N5","sfc1":"K102","sfk1":"20:05","sfs1":10,"sfp1":"C10","sfc2":"K104","sfk2":"21:40","sfs2":6,"sfp2":"C6","gdc":5,"gdp":"空C5","qgc":2,"qgy":"待排","cnc":3,"cnp":"C3","qcc2":1,"qcy2":"检修","qsum1":3,"zyCarText1":"三调4辆","crc1":2,"ljz1":0,"zjz":1,"zc1":3,"xc1":1,"rg1":0,"haj":0,"sj":0,"hj":2,"qep1":1,"wdr":"施工影响","dzs1":"C2","zcd":"一站台C3"}'
R=$(jpost $J2 $BASE/api/reports "{\"stationId\":1,\"reportDate\":\"$TODAY\",\"shift\":\"NIGHT\",\"data\":$DATA}")
ck "录入报表" 'echo $R | grep -q "\"saved\":true"'
R=$(curl -s -b $J2 $H "$BASE/api/reports?from=$TODAY&to=$TODAY")
ck "查询到记录" 'echo $R | grep -q "sdc1"'
ck "到达行数独立保存" 'echo $R | grep -q "\"_rows_arrive\":3"'
ck "发出行数独立保存" 'echo $R | grep -q "\"_rows_depart\":2"'
ck "车站名中文正常" 'echo $R | grep -q "云岭北"'

echo "== 6 调度可代为填报车站报表（新规则），日期超窗应拒绝 =="
R=$(jpost $J3 $BASE/api/reports "{\"stationId\":1,\"reportDate\":\"$TODAY\",\"shift\":\"DAY\",\"data\":$DATA}")
ck "调度可填报" 'echo $R | grep -q "\"saved\":true"'
# 同一站同一班次重复提交：应覆盖而不是新增
DATA2='{"_rows_arrive":1,"_rows_depart":1,"sds1":99,"sfs1":88}'
R=$(jpost $J3 $BASE/api/reports "{\"stationId\":1,\"reportDate\":\"$TODAY\",\"shift\":\"DAY\",\"data\":$DATA2}")
ck "重复提交成功" 'echo $R | grep -q "\"saved\":true"'
R=$(curl -s -b $J1 $H "$BASE/api/reports?from=$TODAY&to=$TODAY&stationId=1&shift=DAY")
ck "重复提交不新增记录" '[ $(echo $R | grep -o "\"reportDate\":\"$TODAY\"" | wc -l) -eq 1 ]'
ck "重复提交为覆盖更新" 'echo $R | grep -q "\"sds1\":99"'
OLD=$(date -d "-2 days" +%F)
R=$(jpost $J3 $BASE/api/reports "{\"stationId\":1,\"reportDate\":\"$OLD\",\"shift\":\"DAY\",\"data\":$DATA}")
ck "超窗拒绝(调度)" 'echo $R | grep -q "只能填报"'
R=$(jpost $J2 $BASE/api/reports "{\"reportDate\":\"$OLD\",\"shift\":\"NIGHT\",\"data\":$DATA}")
ck "超窗拒绝(车站)" 'echo $R | grep -q "只能填报"'
echo "== 7 dispatch 上传命令（多附件 + 任意格式，下发 S01、S02）=="
printf '%%PDF-1.4\n%%test-attachment\n' > test-cmd.pdf
printf 'ODF-demo-bytes' > test-cmd.odf
printf 'PK-zip-demo' > test-cmd.zip
J=$(curl -s -b $J1 $H $BASE/api/meta/stations)
S1=$(echo "$J" | sed -n 's/.*"id":\([0-9]*\),"code":"S01".*/\1/p')
S2=$(echo "$J" | sed -n 's/.*"id":\([0-9]*\),"code":"S02".*/\1/p')
printf '关于加强冬季运输安全的通知' > title.txt
printf '调度令2026-118号' > docno.txt
printf '集团公司调度所' > src.txt
# 注意：中文表单字段必须用 -F "name=<文件" 方式，避免 Git Bash 把参数转成 GBK 导致乱码
R=$(curl -s -b $J3 -H "X-Requested-With: XMLHttpRequest" \
  -F "title=<title.txt" -F "docNo=<docno.txt" -F "sourceUnit=<src.txt" -F "cmdDate=$TODAY" -F "stationIds=$S1,$S2" \
  -F "files=@test-cmd.pdf;type=application/pdf" \
  -F "files=@test-cmd.odf" \
  -F "files=@test-cmd.zip" \
  $BASE/api/commands)
rm -f test-cmd.pdf test-cmd.odf test-cmd.zip title.txt docno.txt src.txt
ck "上传命令(3附件)" 'echo $R | grep -q "\"ok\":true"'
CMDID=$(echo $R | grep -o '"id":[0-9]*' | head -1 | cut -d: -f2)
R=$(curl -s -b $J3 $H $BASE/api/commands/$CMDID)
ck "附件数=3" '[ $(echo $R | grep -o "\"path\":\"/api/commands/[0-9]*/files/[0-9]*\"" | wc -l) -eq 3 ]'
ck "命令标题中文正常" 'echo $R | grep -q "关于加强冬季运输安全的通知"'

echo "== 8 s01 待签与签收 =="
R=$(curl -s -b $J2 $H $BASE/api/meta/pending)
ck "待签1条" 'echo $R | grep -q "\"data\":1"'
R=$(curl -s -b $J2 $H "$BASE/api/commands?mine=unsigned")
ck "待签列表" 'echo $R | grep -q "2026-118"'
R=$(jpost $J2 $BASE/api/commands/$CMDID/sign '{"signUser":"王值班"}')
ck "签收成功(手填签收人)" 'echo $R | grep -q "\"signed\":true"'
R=$(curl -s -b $J2 $H "$BASE/api/commands/$CMDID")
ck "签收人已记录" 'echo $R | grep -q "王值班"'
R=$(jpost $J2 $BASE/api/commands/$CMDID/sign '{"signUser":"重复"}')
ck "重复签收拦截" 'echo $R | grep -q "已签收"'
R=$(curl -s -b $J2 $H $BASE/api/meta/pending)
ck "签后待签0" 'echo $R | grep -q "\"data\":0"'

echo "== 9 s03 不在下发范围 =="
R=$(jpost $J4 $BASE/api/auth/login '{"username":"s03","password":"123456"}')
R=$(jpost $J4 $BASE/api/auth/change-password '{"oldPassword":"123456","newPassword":"Station@03"}')
R=$(curl -s -b $J4 $H "$BASE/api/commands")
ck "s03无该命令" '! echo $R | grep -q "2026-118"'
R=$(jpost $J4 $BASE/api/commands/$CMDID/sign '{"signUser":"越权"}')
ck "越权签收拦截" 'echo $R | grep -q "未下发到本站"'

echo "== 10 dispatch 督办清单 =="
R=$(curl -s -b $J3 $H $BASE/api/commands/$CMDID/receipts)
ck "清单含2站" '[ $(echo $R | grep -o "stationName" | wc -l) -eq 2 ]'
ck "s01已签(手填签收人)" 'echo $R | grep -q "王值班"'

echo "== 11 导出与附件下载 =="
curl -s -b $J1 -o /tmp/report.xlsx "$BASE/api/reports/export?from=$TODAY&to=$TODAY&mode=DETAIL"
ck "报表xlsx" 'head -c 2 /tmp/report.xlsx | grep -q PK'
curl -s -b $J1 -o /tmp/report-sum.xlsx "$BASE/api/reports/export?from=$TODAY&to=$TODAY&mode=SUMMARY"
ck "汇总xlsx" 'head -c 2 /tmp/report-sum.xlsx | grep -q PK'
curl -s -b $J3 -o /tmp/receipts.xlsx "$BASE/api/commands/$CMDID/receipts/export"
ck "签收xlsx" 'head -c 2 /tmp/receipts.xlsx | grep -q PK'
CODE=$(curl -s -b $J2 $H -o /tmp/dl.pdf -w "%{http_code}" "$BASE/api/commands/$CMDID/file")
ck "附件下载" '[ "$CODE" = "200" ]'
CODE=$(curl -s -b $J4 $H -o /dev/null -w "%{http_code}" "$BASE/api/commands/$CMDID/file")
ck "s03下载附件被拒" '[ "$CODE" = "403" ] || [ "$CODE" = "404" ]'

echo "== 12 手动归档（无超期数据应为0）=="
R=$(curl -s -b $J1 $H -X POST $BASE/api/admin/archive-run)
ck "归档执行" 'echo $R | grep -q "\"data\":0"'

echo "== 13 审计日志 =="
R=$(curl -s -b $J1 $H "$BASE/api/admin/logs?page=1&size=10")
ck "日志有签收记录" 'echo $R | grep -q "CMD_SIGN"'

echo "== 14 归档查询开关 =="
R=$(curl -s -b $J2 $H "$BASE/api/reports?from=$TODAY&to=$TODAY&archive=true")
ck "归档可查(开)" 'echo $R | grep -q "\"ok\":true"'
curl -s -b $J1 $H -X PUT --data-binary '{"archiveVisibleToStation":false}' $BASE/api/admin/config/settings > /dev/null
R=$(curl -s -b $J2 $H "$BASE/api/reports?from=$TODAY&to=$TODAY&archive=true")
ck "归档关闭拦截" 'echo $R | grep -q "未对车站账号开放"'
curl -s -b $J1 $H -X PUT --data-binary '{"archiveVisibleToStation":true}' $BASE/api/admin/config/settings > /dev/null

echo "== 15 全段汇总（独立池：单独统计、单独接口、车站不可访问） =="
R=$(jpost $J3 $BASE/api/summary "{\"reportDate\":\"$TODAY\",\"shift\":\"DAY\",\"data\":$DATA}")
ck "调度保存汇总" 'echo $R | grep -q "\"saved\":true"'
R=$(curl -s -b $J1 $H "$BASE/api/summary/view?date=$TODAY&shift=DAY")
ck "汇总视图含来源车站" 'echo $R | grep -q "sources" && echo $R | grep -q "云岭北"'
ck "手工汇总优先展示" 'echo $R | grep -q "\"manual\":true"'
ck "汇总视图含自动汇总" 'echo $R | grep -q "autoData"'
R=$(curl -s -b $J2 $H "$BASE/api/summary/view?date=$TODAY&shift=DAY")
ck "车站访问汇总被拒" 'echo $R | grep -q "无权访问全段汇总"'
R=$(curl -s -b $J1 $H "$BASE/api/reports?from=$TODAY&to=$TODAY&stationId=0")
ck "汇总不在各站查询池" 'echo $R | grep -q "已独立统计"'
R=$(curl -s -b $J1 $H "$BASE/api/summary/changes?date=$TODAY&shift=NIGHT&since=2000-01-01%2000:00:00")
ck "变更列表可用" 'echo $R | grep -q "stationName"'
R=$(curl -s -b $J1 $H "$BASE/api/summary/query?from=$(date -d '-3 days' +%F)&to=$TODAY")
ck "汇总查询返回列表" 'echo $R | grep -q "stationCount" && echo $R | grep -q "reportDate"'
curl -s -b $J1 -o /tmp/summary.xlsx "$BASE/api/summary/export?from=$TODAY&to=$TODAY"
ck "汇总导出xlsx" 'head -c 2 /tmp/summary.xlsx | grep -q PK'
R=$(curl -s -b $J2 $H "$BASE/api/summary/query?from=$TODAY&to=$TODAY")
ck "车站不能查汇总" 'echo $R | grep -q "无权访问全段汇总"'

echo "== 15b 单条报表导出 / 车站删除权限 =="
RID=$(curl -s -b $J1 $H "$BASE/api/reports?from=$TODAY&to=$TODAY&stationId=1&shift=NIGHT" | grep -o '"id":[0-9]*' | head -1 | cut -d: -f2)
curl -s -b $J1 -o /tmp/one.xlsx "$BASE/api/reports/$RID/export"
ck "单条导出xlsx" 'head -c 2 /tmp/one.xlsx | grep -q PK'
# 造一条昨日报表，验证车站不能删超过“当班+下一日”的记录
# 注意：凌晨 0–6 点前一日夜班仍属“当班”，此时该删除是允许的，跳过该断言
if [ "$(date +%H)" -lt 6 ]; then
  echo "  SKIP 凌晨 0–6 点前一日属当班范围，跳过“超范围删除”断言"
else
  R=$(jpost $J3 $BASE/api/reports "{\"stationId\":1,\"reportDate\":\"$(date -d '-1 day' +%F)\",\"shift\":\"DAY\",\"data\":$DATA}")
  OLDID=$(curl -s -b $J1 $H "$BASE/api/reports?from=$(date -d '-1 day' +%F)&to=$(date -d '-1 day' +%F)&stationId=1&shift=DAY" | grep -o '"id":[0-9]*' | head -1 | cut -d: -f2)
  R=$(curl -s -b $J2 -H "X-Requested-With: XMLHttpRequest" -X DELETE "$BASE/api/reports/$OLDID")
  ck "车站不能删超范围报表" 'echo $R | grep -q "只能删除"'
fi
R=$(curl -s -b $J2 -H "X-Requested-With: XMLHttpRequest" -X DELETE "$BASE/api/reports/$RID")
ck "车站可删本站当班报表" 'echo $R | grep -q "\"ok\":true"'
R=$(curl -s -b $J1 $H "$BASE/api/reports?from=$TODAY&to=$TODAY&stationId=1&shift=NIGHT")
ck "删除后记录消失" '! echo $R | grep -q "sdc1"'

echo "== 15c 汇总逐项独立：文本不参与数值累加、数值独立求和 =="
R=$(jpost $J3 $BASE/api/reports "{\"stationId\":2,\"reportDate\":\"$TODAY\",\"shift\":\"DAY\",\"data\":{\"_rows_arrive\":1,\"_rows_depart\":1,\"sdc1\":\"1234\",\"sds1\":5,\"sfs1\":7}}")
ck "第二站报表已提交" 'echo $R | grep -q "\"saved\":true"'
R=$(curl -s -b $J1 $H "$BASE/api/summary/view?date=$TODAY&shift=DAY")
ck "新上报后改为实时汇总" 'echo $R | grep -q "\"manual\":false"'
ck "文本字段独立拼接" 'echo $R | grep -q "青石涧：1234"'
ck "数值字段独立求和" 'echo $R | grep -q "\"sds1\":104"'
R=$(jpost $J3 $BASE/api/reports "{\"stationId\":3,\"reportDate\":\"$TODAY\",\"shift\":\"DAY\",\"data\":{\"_rows_arrive\":3,\"_rows_depart\":1,\"sds1\":1,\"sds2\":2,\"sds3\":3,\"sfs1\":1}}")
ck "多行报表已提交" 'echo $R | grep -q "\"saved\":true"'
R=$(curl -s -b $J1 $H "$BASE/api/summary/view?date=$TODAY&shift=DAY")
# autoData 中行数应折叠为 1，且第2/3行车数并入 sds1（用 node 精确解析，避免 sourcesData 干扰）
if command -v node >/dev/null 2>&1; then
  V=$(echo "$R" | node -e "let s='';process.stdin.on('data',d=>s+=d).on('end',()=>{const a=JSON.parse(s).data.autoData||{};process.stdout.write(String(a._rows_arrive)+'|'+a.sds1+'|'+(a.sds2===undefined?'none':a.sds2));});")
  ck "运输表折叠为1行" '[ "$(echo "$V" | cut -d"|" -f1)" = "1" ]'
  ck "第2/3行已并入第1行" '[ "$(echo "$V" | cut -d"|" -f2)" = "110" ] && [ "$(echo "$V" | cut -d"|" -f3)" = "none" ]'
else
  echo "  SKIP 无 node，跳过折叠断言"
fi

echo "== 15d 车站删除（无业务数据可删，有数据拦截） =="
R=$(jpost $J1 $BASE/api/admin/stations '{"code":"T99","name":"测试删除站","sortNo":99}')
ck "新增测试车站" 'echo $R | grep -q "\"ok\":true"'
TID=$(curl -s -b $J1 $H "$BASE/api/admin/stations" | sed -n 's/.*"id":\([0-9]*\),"code":"T99".*/\1/p')
R=$(curl -s -b $J1 -H "X-Requested-With: XMLHttpRequest" -X DELETE "$BASE/api/admin/stations/$TID")
ck "空车站可删除" 'echo $R | grep -q "\"ok\":true"'
R=$(curl -s -b $J1 -H "X-Requested-With: XMLHttpRequest" -X DELETE "$BASE/api/admin/stations/1")
ck "有报表车站删除被拦截" 'echo $R | grep -q "业务数据"'

echo "== 16 车站数据隔离（s02 查不到 s01 明细）=="
jpost /tmp/s02.jar $BASE/api/auth/login '{"username":"s02","password":"123456"}' > /dev/null
jpost /tmp/s02.jar $BASE/api/auth/change-password '{"oldPassword":"123456","newPassword":"Station@02"}' > /dev/null
R=$(curl -s -b /tmp/s02.jar $H "$BASE/api/reports?from=$TODAY&to=$TODAY")
ck "s02仅见本站" '! echo $R | grep -q "云岭北"'

echo "== 17 账号管理（删除非管理员 / 不可新增段管理员） =="
R=$(jpost $J1 $BASE/api/admin/users '{"username":"t_del01","password":"123456","realName":"临时账号","role":"STATION","stationId":1}')
ck "新增车站账号" 'echo $R | grep -q "\"ok\":true"'
R=$(jpost $J1 $BASE/api/admin/users '{"username":"t_admin_x","password":"123456","realName":"临时管理员","role":"ADMIN"}')
ck "不能新增段管理员" 'echo $R | grep -q "段管理员"'
ULIST=$(curl -s -b $J1 $H "$BASE/api/admin/users")
TUID=$(echo "$ULIST" | sed -n 's/.*"id":\([0-9]*\),"username":"t_del01".*/\1/p')
ck "找到临时账号" '[ -n "$TUID" ]'
R=$(curl -s -b $J1 -H "X-Requested-With: XMLHttpRequest" -X DELETE "$BASE/api/admin/users/$TUID")
ck "删除非管理员账号" 'echo $R | grep -q "\"ok\":true"'
ck "账号已删除" '! curl -s -b $J1 $H "$BASE/api/admin/users" | grep -q "t_del01"'
AID=$(echo "$ULIST" | sed -n 's/.*"id":\([0-9]*\),"username":"admin".*/\1/p')
R=$(curl -s -b $J1 -H "X-Requested-With: XMLHttpRequest" -X DELETE "$BASE/api/admin/users/$AID")
ck "内置段管理员不可删除" 'echo $R | grep -q "不可删除"'

echo "== 18 报表变更字段（来源弹窗只高亮本次变更） =="
jpost $J1 $BASE/api/reports "{\"stationId\":3,\"reportDate\":\"$TODAY\",\"shift\":\"DAY\",\"data\":{\"crc\":5}}" > /dev/null
jpost $J1 $BASE/api/reports "{\"stationId\":3,\"reportDate\":\"$TODAY\",\"shift\":\"DAY\",\"data\":{\"crc\":6}}" > /dev/null
R=$(curl -s -b $J1 $H "$BASE/api/reports?from=$TODAY&to=$TODAY&stationId=3&shift=DAY")
ck "仅记录变化字段" 'echo $R | grep -q "\"changedKeys\":\[\"crc\"\]"'

echo "== 19 汇总自动保存（06:00/18:00 定时任务同一逻辑） =="
R=$(jpost $J1 $BASE/api/admin/summary-auto-save "{\"date\":\"$TODAY\",\"shift\":\"DAY\"}")
ck "自动保存当日白班汇总" 'echo $R | grep -q "\"saved\":true"'
R=$(jpost $J1 $BASE/api/admin/summary-auto-save '{"date":"2020-01-01","shift":"DAY"}')
ck "无车站数据不保存" 'echo $R | grep -q "\"saved\":false"'

echo ""
echo "================================"
echo "PASS=$PASS FAIL=$FAIL"
