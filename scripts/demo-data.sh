#!/bin/bash
# ============================================================================
# 生成一套演示/测试数据（一个完整测试案例）
#   云岭北：一班 + 二班 完整报表（含运输、结存、承认车、文本）
#   青石涧：一班 + 二班 简表（用于汇总多站叠加）
#   一条调度命令（2 个附件，下发 3 个车站）
# 前置：服务已启动且为全新数据库（admin/s01/s02 初始密码 123456）
# 用法：bash scripts/demo-data.sh [http://127.0.0.1:8080]
# ============================================================================
set -u
BASE=${1:-http://127.0.0.1:8080}
H='-H Content-Type:application/json -H X-Requested-With:XMLHttpRequest'
TODAY=$(date +%F)
J1=/tmp/demo_admin.jar; J2=/tmp/demo_s01.jar; J3=/tmp/demo_s02.jar
rm -f $J1 $J2 $J3
PASS=0; FAIL=0
ck() { if eval "$2"; then PASS=$((PASS+1)); echo "  OK   $1"; else FAIL=$((FAIL+1)); echo "  FAIL $1"; fi; }
post() { printf '%s' "$3" > /tmp/demo_body.json; curl -s -b "$1" -c "$1" $H --data-binary @/tmp/demo_body.json "$2"; }

echo "== 登录 =="
R=$(post $J1 "$BASE/api/auth/login" '{"username":"admin","password":"123456"}')
ck "admin 登录" 'echo $R | grep -q "\"ok\":true"'
R=$(post $J2 "$BASE/api/auth/login" '{"username":"s01","password":"123456"}')
ck "s01 登录" 'echo $R | grep -q "\"ok\":true"'
R=$(post $J3 "$BASE/api/auth/login" '{"username":"s02","password":"123456"}')
ck "s02 登录" 'echo $R | grep -q "\"ok\":true"'

S1=$(curl -s -b $J1 $H "$BASE/api/meta/stations" | sed -n 's/.*"id":\([0-9]*\),"code":"S01".*/\1/p')
S2=$(curl -s -b $J1 $H "$BASE/api/meta/stations" | sed -n 's/.*"id":\([0-9]*\),"code":"S02".*/\1/p')
S3=$(curl -s -b $J1 $H "$BASE/api/meta/stations" | sed -n 's/.*"id":\([0-9]*\),"code":"S03".*/\1/p')
echo "  车站：云岭北=$S1 青石涧=$S2 白马河=$S3"

echo "== 云岭北 · 一班（白班）报表 =="
cat > /tmp/demo_day1.json <<EOF
{"reportDate":"$TODAY","shift":"DAY","data":{
"_rows_arrive":2,"_rows_depart":2,
"sdc1":"K101","sdk1":"09:10","sds1":12,"sdp1":"C12 煤炭",
"sdc2":"K103","sdk2":"11:40","sds2":8,"sdp2":"P8 水泥",
"sfc1":"K102","sfk1":"10:05","sfs1":10,"sfp1":"C10 煤炭",
"sfc2":"K104","sfk2":"14:20","sfs2":6,"sfp2":"C6 焦炭",
"gcc":5,"gcp":"空C5","qgc":2,"qgy":"待排",
"xcc":3,"xcp":"C3 矿粉","qxc":1,"qxy":"检修",
"cgc":4,"cgp":"C4","qcc":0,"qcy":"",
"pgc":6,"pgp":"P6","qpc1":1,"qpy1":"待修",
"ggc":2,"ggp":"G2","qac":0,"qay":"",
"ngc":3,"ngp":"N3","qnc":0,"qny":"",
"qic":1,"qip":"非T1","qyc":0,"qyy":"",
"qec":1,"qsum":4,
"zyCarText":"三调 2 辆，货场 1 辆",
"crc":6,"zc":5,"xc":3,
"dzs":"C2","qep":2,
"wdy":"K101 晚点 20 分钟，影响装车 1 车",
"zcd1":"一站台 C3、二站台 C2"
}}
EOF
R=$(curl -s -b $J2 $H --data-binary @/tmp/demo_day1.json "$BASE/api/reports")
ck "云岭北 一班 已提交" 'echo $R | grep -q "\"saved\":true"'

echo "== 云岭北 · 二班（夜班）报表 =="
cat > /tmp/demo_night1.json <<EOF
{"reportDate":"$TODAY","shift":"NIGHT","data":{
"_rows_arrive":2,"_rows_depart":1,
"jsdc1":"K105","jsdk1":"20:30","jsds1":9,"jsdp1":"C9 煤炭",
"jsdc2":"K107","jsdk2":"23:10","jsds2":4,"jsdp2":"N4 钢材",
"jsfc1":"K106","jsfk1":"22:05","jsfs1":7,"jsfp1":"C7 焦炭",
"gdc":3,"gdp":"空C3","qgc2":1,"qgy2":"待排",
"xdc":2,"xdp":"C2","qxc2":0,"qxy2":"",
"cnc":5,"cnp":"C5","qcc2":0,"qcy2":"",
"pnc":4,"pnp":"P4","qpc2":1,"qpy2":"待修",
"gnc":1,"gnp":"G1","qac2":0,"qay2":"",
"nnc":2,"nnp":"N2","qnc2":0,"qny2":"",
"tac":0,"tap":"","qyc2":0,"qyy2":"",
"qec1":1,"qsum1":2,
"zyCarText1":"三调 1 辆",
"crc1":4,"ljz1":0,"zjz":1,"zc1":3,"xc1":2,
"rg1":0,"haj":0,"sj":0,"hj":4,
"dzs1":"C1","qep1":1,
"wdr":"夜间施工 1 小时，未影响装卸",
"zcd":"一站台 C2"
}}
EOF
R=$(curl -s -b $J2 $H --data-binary @/tmp/demo_night1.json "$BASE/api/reports")
ck "云岭北 二班 已提交" 'echo $R | grep -q "\"saved\":true"'

echo "== 青石涧 · 一班/二班报表 =="
cat > /tmp/demo_day2.json <<EOF
{"reportDate":"$TODAY","shift":"DAY","data":{
"_rows_arrive":1,"_rows_depart":1,
"sdc1":"K201","sdk1":"08:30","sds1":6,"sdp1":"C6 粮食",
"sfc1":"K202","sfk1":"12:10","sfs1":5,"sfp1":"C5 粮食",
"gcc":2,"gcp":"空C2","qgc":0,"qgy":"",
"xcc":1,"xcp":"C1","qxc":0,"qxy":"",
"cgc":3,"cgp":"C3","qcc":0,"qcy":"",
"pgc":1,"pgp":"P1","qpc1":0,"qpy1":"",
"ggc":0,"ggp":"","qac":0,"qay":"",
"ngc":0,"ngp":"","qnc":0,"qny":"",
"qic":0,"qip":"","qyc":0,"qyy":"",
"qec":0,"qsum":0,
"zyCarText":"货场 1 辆",
"crc":2,"zc":2,"xc":1,
"dzs":"","qep":0,
"wdy":"","zcd1":""
}}
EOF
R=$(curl -s -b $J3 $H --data-binary @/tmp/demo_day2.json "$BASE/api/reports")
ck "青石涧 一班 已提交" 'echo $R | grep -q "\"saved\":true"'

cat > /tmp/demo_night2.json <<EOF
{"reportDate":"$TODAY","shift":"NIGHT","data":{
"_rows_arrive":1,"_rows_depart":1,
"jsdc1":"K205","jsdk1":"21:20","jsds1":3,"jsdp1":"C3 化肥",
"jsfc1":"K206","jsfk1":"23:40","jsfs1":2,"jsfp1":"C2 化肥",
"gdc":1,"gdp":"空C1","qgc2":0,"qgy2":"",
"xdc":0,"xdp":"","qxc2":0,"qxy2":"",
"cnc":2,"cnp":"C2","qcc2":0,"qcy2":"",
"pnc":0,"pnp":"","qpc2":0,"qpy2":"",
"gnc":0,"gnp":"","qac2":0,"qay2":"",
"nnc":0,"nnp":"","qnc2":0,"qny2":"",
"tac":0,"tap":"","qyc2":0,"qyy2":"",
"qec1":0,"qsum1":0,
"zyCarText1":"",
"crc1":1,"ljz1":0,"zjz":0,"zc1":1,"xc1":0,
"rg1":0,"haj":0,"sj":0,"hj":1,
"dzs1":"","qep1":0,
"wdr":"","zcd":""
}}
EOF
R=$(curl -s -b $J3 $H --data-binary @/tmp/demo_night2.json "$BASE/api/reports")
ck "青石涧 二班 已提交" 'echo $R | grep -q "\"saved\":true"'

echo "== 调度命令（2 个附件，下发 3 站） =="
printf '%%PDF-1.4\n%% demo command\n' > demo-notice.pdf
printf '作业计划：一班 装车 5 车，二班 装车 3 车。\n' > demo-plan.txt
printf '关于做好冬季运输组织工作的通知' > demo_title.txt
printf '赤车调〔2026〕45号' > demo_docno.txt
printf '赤峰车务段调度所' > demo_src.txt
R=$(curl -s -b $J1 -H "X-Requested-With: XMLHttpRequest" \
  -F "title=<demo_title.txt" -F "docNo=<demo_docno.txt" -F "sourceUnit=<demo_src.txt" \
  -F "cmdDate=$TODAY" -F "stationIds=$S1,$S2,$S3" \
  -F "files=@demo-notice.pdf;type=application/pdf" \
  -F "files=@demo-plan.txt;type=text/plain" \
  "$BASE/api/commands")
rm -f demo-notice.pdf demo-plan.txt demo_title.txt demo_docno.txt demo_src.txt
ck "命令已上传并下发" 'echo $R | grep -q "\"ok\":true"'
ck "下发3站" 'echo $R | grep -q "\"targetCount\":3"'

echo "== 生成一条“最后一次修改”的汇总（演示汇总页默认展示手工数据） =="
if command -v node >/dev/null 2>&1; then
  curl -s -b $J1 $H "$BASE/api/summary/view?date=$TODAY&shift=DAY" > demo_view.json
  node -e "
    const fs=require('fs');
    const v=JSON.parse(fs.readFileSync('demo_view.json','utf8'));
    const data=v.data.autoData||{};
    fs.writeFileSync('demo_summary.json', JSON.stringify({reportDate:process.argv[1],shift:'DAY',data:data}));
  " "$TODAY"
  R=$(curl -s -b $J1 $H --data-binary @demo_summary.json "$BASE/api/summary")
  rm -f demo_view.json demo_summary.json
  ck "汇总已保存(手工)" 'echo $R | grep -q "\"saved\":true"'
else
  echo "  SKIP 未检测到 node，跳过汇总保存"
fi

echo
echo "================================================"
echo "样例数据生成完成：PASS=$PASS FAIL=$FAIL"
echo "查看方式："
echo "  1) admin/123456 → 报表查询：可见 云岭北、青石涧 今日一班/二班记录"
echo "  2) admin/123456 → 汇总填报：默认显示 2 站自动汇总，来源标签逐站列出"
echo "  3) admin/123456 → 汇总查询：区间查询 + 查看/导出"
echo "  4) s01/123456 → 命令签收：可见 1 条待签命令（2 个附件）"
echo "  5) s01/123456 → 报表查询：可看到“删除”按钮（当班/次日）"
echo "日期：$TODAY"
