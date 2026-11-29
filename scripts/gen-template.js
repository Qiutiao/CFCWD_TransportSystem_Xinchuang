/**
 * 生成「车站运输数据日报表」模板 v6
 * v6：结存区块「欠出车」组的文本列由「车种、车数及品类」改为「原因」
 * 依据用户 2026-11-26 第三轮调整：
 *  1) 二班结存标题 →「次日 6:00 结存」
 *  2) 作业车分布 → 文本（同本班计划未兑现原因）
 *  3) 一班承认车与装卸 → 当日承认车及装车（承认车/装车/卸车）+ 落空车与入关
 *  4) 二班承认车与装卸 → 当日承认车及装车（承认车/落空车/增加装车/装车/卸车）+ 点后承认车（入关/哈局/沈局/合计）
 *  5) 欠配车情况：欠配车种车数（文本）+ 欠配车合计数
 *  6) 实际到达/实际发出 → 到达/发出
 *  7) 到达、发出各自一套“增加一行/删除末行”，行数独立（_rows_arrive / _rows_depart）
 * 用法：node scripts/gen-template.js > src/main/resources/dbinit/report-template.json
 */
'use strict';

function num(key, label) {
  return { key: key, label: label, type: 'number', sum: true };
}
function txt(key, label) {
  return { key: key, label: label, type: 'text' };
}

// 运输表：到达、发出各一张子表，各带独立行数
function trafficSection(prefix, label) {
  return {
    type: 'matrix',
    key: prefix + 'traffic',
    label: label,
    tables: [
      {
        key: 'arrive',
        label: '到达',
        minRows: 1, maxRows: 99, defaultRows: 1,
        columns: [
          { group: '', fields: [
            txt(prefix + 'sdc{n}', '车次'),
            txt(prefix + 'sdk{n}', '时刻'),
            num(prefix + 'sds{n}', '车数'),
            txt(prefix + 'sdp{n}', '车种、车数及品类')
          ] }
        ]
      },
      {
        key: 'depart',
        label: '发出',
        minRows: 1, maxRows: 99, defaultRows: 1,
        columns: [
          { group: '', fields: [
            txt(prefix + 'sfc{n}', '车次'),
            txt(prefix + 'sfk{n}', '时刻'),
            num(prefix + 'sfs{n}', '车数'),
            txt(prefix + 'sfp{n}', '车种、车数及品类')
          ] }
        ]
      }
    ]
  };
}

// 结存表：结存 + 欠出车 两组同结构；末行为“合计”（只填欠出车数）
function balanceSection(label, rows, oweTotalKey) {
  var all = rows.concat([{ label: '合计', keys: { cnt: null, desc: null, ocnt: oweTotalKey, odesc: null } }]);
  return {
    type: 'balance',
    key: 'balance',
    label: label,
    groups: [
      { label: '结存', columns: [
        { key: 'cnt', label: '车数', type: 'number' },
        { key: 'desc', label: '车种、车数及品类', type: 'text' }
      ] },
      { label: '欠出车', columns: [
        { key: 'ocnt', label: '车数', type: 'number' },
        { key: 'odesc', label: '原因', type: 'text' }
      ] }
    ],
    rows: all
  };
}

var dayBalance = balanceSection('当日 18:00 结存', [
  { label: '待挂', keys: { cnt: 'gcc', desc: 'gcp', ocnt: 'qgc', odesc: 'qgy' } },
  { label: '待卸', keys: { cnt: 'xcc', desc: 'xcp', ocnt: 'qxc', odesc: 'qxy' } },
  { label: 'C', keys: { cnt: 'cgc', desc: 'cgp', ocnt: 'qcc', odesc: 'qcy' } },
  { label: 'P', keys: { cnt: 'pgc', desc: 'pgp', ocnt: 'qpc1', odesc: 'qpy1' } },
  { label: 'G', keys: { cnt: 'ggc', desc: 'ggp', ocnt: 'qac', odesc: 'qay' } },
  { label: 'N', keys: { cnt: 'ngc', desc: 'ngp', ocnt: 'qnc', odesc: 'qny' } },
  { label: '其他', keys: { cnt: 'qic', desc: 'qip', ocnt: 'qyc', odesc: 'qyy' } },
  { label: '机车', keys: { cnt: 'qec', desc: null, ocnt: null, odesc: null } }
], 'qsum');

var nightBalance = balanceSection('次日 6:00 结存', [
  { label: '待挂', keys: { cnt: 'gdc', desc: 'gdp', ocnt: 'qgc2', odesc: 'qgy2' } },
  { label: '待卸', keys: { cnt: 'xdc', desc: 'xdp', ocnt: 'qxc2', odesc: 'qxy2' } },
  { label: 'C', keys: { cnt: 'cnc', desc: 'cnp', ocnt: 'qcc2', odesc: 'qcy2' } },
  { label: 'P', keys: { cnt: 'pnc', desc: 'pnp', ocnt: 'qpc2', odesc: 'qpy2' } },
  { label: 'G', keys: { cnt: 'gnc', desc: 'gnp', ocnt: 'qac2', odesc: 'qay2' } },
  { label: 'N', keys: { cnt: 'nnc', desc: 'nnp', ocnt: 'qnc2', odesc: 'qny2' } },
  { label: '其他', keys: { cnt: 'tac', desc: 'tap', ocnt: 'qyc2', odesc: 'qyy2' } },
  { label: '机车', keys: { cnt: 'qec1', desc: null, ocnt: null, odesc: null } }
], 'qsum1');

function tpl() {
  return {
    version: 6,
    name: '车站运输数据日报表',
    remark: '一班=白班06:00-18:00（当日18:00结存）；二班=夜班18:00-次日06:00（次日6:00结存）。'
      + '到达、发出各自独立计行（默认1行，最多99行）；字段 key 沿用既有系统命名。',
    shifts: {
      DAY: {
        label: '一班（白班 06:00–18:00）',
        sections: [
          trafficSection('', '运输情况（一班）'),
          dayBalance,
          { type: 'text', key: 'zyCarText', label: '作业车分布', rows: 3 },
          { type: 'text', key: 'wdy', label: '本班计划未兑现原因', rows: 3 },
          {
            type: 'fields', key: 'dayExtra', label: '承认车与装卸（一班）',
            groups: [
              { label: '当日承认车及装车', fields: [
                num('crc', '承认车'), num('zc', '装车'), num('xc', '卸车')
              ] }
            ]
          },
          {
            type: 'fields', key: 'oweInfo', label: '欠配车情况',
            fields: [
              { key: 'dzs', label: '欠配车种、车数', type: 'textarea', rows: 2 },
              num('qep', '欠配车合计数')
            ]
          },
          { type: 'text', key: 'zcd1', label: '装车地点、车种、车数及品类（一班）', rows: 3 }
        ],
        listColumns: ['qsum', 'qep', 'crc', 'zc', 'xc']
      },
      NIGHT: {
        label: '二班（夜班 18:00–次日 06:00）',
        sections: [
          trafficSection('j', '运输情况（二班）'),
          nightBalance,
          { type: 'text', key: 'zyCarText1', label: '作业车分布', rows: 3 },
          { type: 'text', key: 'wdr', label: '本班计划未兑现原因', rows: 3 },
          {
            type: 'fields', key: 'nightExtra', label: '承认车与装卸（二班）',
            groups: [
              { label: '当日承认车及装车', fields: [
                num('crc1', '承认车'), num('ljz1', '落空车'), num('zjz', '增加装车'),
                num('zc1', '装车'), num('xc1', '卸车')
              ] },
              { label: '点后承认车', fields: [
                num('rg1', '入关'), num('haj', '哈局'), num('sj', '沈局'), num('hj', '合计')
              ] }
            ]
          },
          {
            type: 'fields', key: 'oweInfo', label: '欠配车情况',
            fields: [
              { key: 'dzs1', label: '欠配车种、车数', type: 'textarea', rows: 2 },
              num('qep1', '欠配车合计数')
            ]
          },
          { type: 'text', key: 'zcd', label: '装车地点、车种、车数及品类（二班）', rows: 3 }
        ],
        listColumns: ['qsum1', 'qep1', 'crc1', 'zc1', 'xc1']
      }
    },
    checks: []
  };
}

process.stdout.write(JSON.stringify(tpl(), null, 2) + '\n');
