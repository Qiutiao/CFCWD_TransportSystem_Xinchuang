/* 车站运输数据日报表 v3
 * - 运输表：实际到达/实际发出，默认 1 行，可 + 增加（最多 99 行）
 * - 结存表：结存 + 欠出车 两组同结构，均归入“当日 6:00/18:00 结存”
 * - 填报入口：集成在「报表查询」里，点“报表录入”打开表单
 */
(function () {

  var MAX_ROWS_KEY = '_rows';
  var ROW_META_PREFIX = '_rows_';

  /* ================= 按模板渲染区块（只读/可编辑） ================= */
  window.ReportSections = {
    props: {
      sections: { type: Array, default: function () { return []; } },
      model: { type: Object, required: true },
      readonly: { type: Boolean, default: false },
      highlight: { type: Boolean, default: false },
      /** 来源弹窗：只高亮本次上报表单中发生变化的字段 */
      highlightKeys: { type: Array, default: function () { return []; } },
      /** 汇总页使用：结存 / 欠出车 拆成两张表格（车站填报弹窗仍为一张合并表） */
      splitBalance: { type: Boolean, default: false }
    },
    template: `
    <div class="rs">
      <template v-for="sec in sections" :key="sec.key">

        <!-- 运输情况：到达、发出各一张子表，各自独立计行 -->
        <template v-if="sec.type==='matrix'">
          <div class="rs-title">{{ sec.label }}</div>
          <template v-for="tb in sec.tables" :key="tb.key">
            <div class="rs-subtitle">
              <span>{{ tb.label }}</span>
              <span v-if="!readonly" class="rs-rowtools">
                共 {{ rowCount(tb) }} 行
                <el-button size="small" type="primary" plain @click="addRow(tb)"
                           :disabled="rowCount(tb) >= (tb.maxRows || 99)">+ 增加一行</el-button>
                <el-button size="small" plain @click="removeRow(tb)"
                           :disabled="rowCount(tb) <= (tb.minRows || 1)">− 删除末行</el-button>
              </span>
            </div>
            <div class="rs-table-wrap">
            <table class="rs-table">
              <thead>
                <tr v-if="hasGroup(tb)">
                  <th rowspan="2" class="w-idx">序号</th>
                  <template v-for="col in tb.columns" :key="col.group">
                    <th :colspan="col.fields.length">{{ col.group }}</th>
                  </template>
                </tr>
                <tr v-if="hasGroup(tb)">
                  <template v-for="col in tb.columns" :key="col.group">
                    <th v-for="fd in col.fields" :key="fd.key">{{ fd.label }}</th>
                  </template>
                </tr>
                <tr v-else>
                  <th class="w-idx">序号</th>
                  <template v-for="col in tb.columns" :key="col.group">
                    <th v-for="fd in col.fields" :key="fd.key">{{ fd.label }}</th>
                  </template>
                </tr>
              </thead>
              <tbody>
                <tr v-for="n in rowCount(tb)" :key="n">
                  <td class="w-idx">{{ n }}</td>
                  <template v-for="col in tb.columns" :key="col.group">
                    <td v-for="fd in col.fields" :key="fd.key">
                      <span v-if="readonly" class="ro" :class="{'hl': hlVal(fd, n)}">{{ val(fd, n) }}</span>
                      <el-input v-else-if="fd.type!=='number'" v-model="model[k(fd,n)]" size="small"></el-input>
                      <el-input-number v-else v-model="model[k(fd,n)]" size="small" :controls="false"
                                       :min="0" style="width:100%"></el-input-number>
                    </td>
                  </template>
                </tr>
              </tbody>
            </table>
            </div>
          </template>
        </template>

        <!-- 结存表：结存 / 欠出车 两组；汇总页（splitBalance）拆为两张表 -->
        <template v-else-if="sec.type==='balance'">
          <div class="rs-title">{{ sec.label }}</div>
          <template v-if="splitBalance">
            <template v-for="g in sec.groups" :key="g.label">
              <div class="rs-subtitle"><span>{{ g.label }}</span></div>
              <div class="rs-table-wrap">
                <table class="rs-table">
                  <thead>
                    <tr>
                      <th class="w-proj">项目</th>
                      <th v-for="c in g.columns" :key="c.key">{{ c.label }}</th>
                    </tr>
                  </thead>
                  <tbody>
                    <tr v-for="row in balRows(sec, g)" :key="row.label">
                      <td class="w-proj">{{ row.label }}</td>
                      <td v-for="c in g.columns" :key="c.key">
                        <template v-if="row.keys[c.key]">
                          <span v-if="readonly" class="ro" :class="{'hl': hl2(row.keys[c.key])}">{{ val2(row.keys[c.key]) }}</span>
                          <el-input v-else-if="c.type!=='number'" v-model="model[row.keys[c.key]]" size="small"></el-input>
                          <el-input-number v-else v-model="model[row.keys[c.key]]" size="small" :controls="false"
                                           :min="0" style="width:100%"></el-input-number>
                        </template>
                        <span v-else class="muted">-</span>
                      </td>
                    </tr>
                  </tbody>
                </table>
              </div>
            </template>
          </template>
          <div v-else class="rs-table-wrap">
          <table class="rs-table">
            <thead>
              <tr>
                <th rowspan="2" class="w-proj">项目</th>
                <th v-for="g in sec.groups" :key="g.label" :colspan="g.columns.length">{{ g.label }}</th>
              </tr>
              <tr>
                <template v-for="g in sec.groups" :key="g.label">
                  <th v-for="c in g.columns" :key="c.key">{{ c.label }}</th>
                </template>
              </tr>
            </thead>
            <tbody>
              <tr v-for="row in sec.rows" :key="row.label">
                <td class="w-proj">{{ row.label }}</td>
                <template v-for="g in sec.groups" :key="g.label">
                  <td v-for="c in g.columns" :key="c.key">
                    <template v-if="row.keys[c.key]">
                      <span v-if="readonly" class="ro" :class="{'hl': hl2(row.keys[c.key])}">{{ val2(row.keys[c.key]) }}</span>
                      <el-input v-else-if="c.type!=='number'" v-model="model[row.keys[c.key]]" size="small"></el-input>
                      <el-input-number v-else v-model="model[row.keys[c.key]]" size="small" :controls="false"
                                       :min="0" style="width:100%"></el-input-number>
                    </template>
                    <span v-else class="muted">-</span>
                  </td>
                </template>
              </tr>
            </tbody>
          </table>
          </div>
        </template>

        <!-- 字段组（可含子分组） -->
        <template v-else-if="sec.type==='fields'">
          <div class="rs-title">{{ sec.label }}</div>
          <template v-if="sec.groups">
            <template v-for="g in sec.groups" :key="g.label">
              <div class="rs-subtitle"><span>{{ g.label }}</span></div>
              <div class="rs-grid">
                <div class="rs-field" v-for="fd in g.fields" :key="fd.key" :class="{'rs-field-full': fd.type==='textarea'}">
                  <label>{{ fd.label }}</label>
                  <span v-if="readonly" class="ro" :class="{'hl': hl2(fd.key)}">{{ val2(fd.key) }}</span>
                  <el-input v-else-if="fd.type==='textarea'" v-model="model[fd.key]" type="textarea" :rows="fd.rows || 2"></el-input>
                  <el-input v-else-if="fd.type==='text'" v-model="model[fd.key]" size="small"></el-input>
                  <el-input-number v-else v-model="model[fd.key]" size="small" :controls="false"
                                   :min="0" style="width:100%"></el-input-number>
                </div>
              </div>
            </template>
          </template>
          <div v-else class="rs-grid">
            <div class="rs-field" v-for="fd in sec.fields" :key="fd.key" :class="{'rs-field-full': fd.type==='textarea'}">
              <label>{{ fd.label }}</label>
              <span v-if="readonly" class="ro" :class="{'hl': hl2(fd.key)}">{{ val2(fd.key) }}</span>
              <el-input v-else-if="fd.type==='textarea'" v-model="model[fd.key]" type="textarea" :rows="fd.rows || 2"></el-input>
              <el-input v-else-if="fd.type==='text'" v-model="model[fd.key]" size="small"></el-input>
              <el-input-number v-else v-model="model[fd.key]" size="small" :controls="false"
                               :min="0" style="width:100%"></el-input-number>
            </div>
          </div>
        </template>

        <!-- 多行文本 -->
        <template v-else-if="sec.type==='text'">
          <div class="rs-title">{{ sec.label }}</div>
          <div class="rs-text">
            <span v-if="readonly" class="ro ro-block" :class="{'hl': hl2(sec.key)}">{{ model[sec.key] || '-' }}</span>
            <el-input v-else v-model="model[sec.key]" type="textarea" :rows="sec.rows || 3"></el-input>
          </div>
        </template>
      </template>
    </div>`,
    methods: {
      k: function (fd, n) {
        return fd.key.replace('{n}', String(n));
      },
      hasGroup: function (tb) {
        return (tb.columns || []).some(function (c) { return c.group; });
      },
      /** 拆分结存表时，该组应展示的项目（合计只在欠出车组、机车只在结存组） */
      balRows: function (sec, g) {
        var numCol = (g.columns || []).filter(function (c) { return c.type === 'number'; })[0];
        if (!numCol) { return sec.rows || []; }
        return (sec.rows || []).filter(function (r) { return r.keys && r.keys[numCol.key]; });
      },
      metaKey: function (tb) {
        return ROW_META_PREFIX + tb.key;
      },
      rowCount: function (tb) {
        var n = Number(this.model[this.metaKey(tb)]);
        // 兼容旧数据（单一 _rows）
        if (!n) { n = Number(this.model[MAX_ROWS_KEY]); }
        if (!n || n < (tb.minRows || 1)) { n = tb.defaultRows || tb.minRows || 1; }
        if (n > (tb.maxRows || 99)) { n = tb.maxRows || 99; }
        return n;
      },
      addRow: function (tb) {
        var cur = this.rowCount(tb);
        if (cur >= (tb.maxRows || 99)) { return; }
        var next = cur + 1;
        var self = this;
        tb.columns.forEach(function (col) {
          col.fields.forEach(function (fd) {
            self.model[fd.key.replace('{n}', String(next))] = fd.type === 'number' ? 0 : '';
          });
        });
        this.model[this.metaKey(tb)] = next;
      },
      removeRow: function (tb) {
        var cur = this.rowCount(tb);
        if (cur <= (tb.minRows || 1)) { return; }
        this.model[this.metaKey(tb)] = cur - 1;
      },
      val: function (fd, n) {
        var v = this.model[this.k(fd, n)];
        return (v === undefined || v === null || v === '') ? '-' : v;
      },
      val2: function (key) {
        var v = this.model[key];
        return (v === undefined || v === null || v === '') ? '-' : v;
      },
      hlVal: function (fd, n) {
        return this.hlKey(this.k(fd, n));
      },
      hl2: function (key) {
        return this.hlKey(key);
      },
      hlKey: function (key) {
        if (!this.highlight || !key) { return false; }
        return (this.highlightKeys || []).indexOf(String(key)) >= 0;
      },
      nonEmpty: function (v) {
        if (v === undefined || v === null || v === '') { return false; }
        if (typeof v === 'number') { return v !== 0; }
        return String(v).trim() !== '' && String(v).trim() !== '-';
      }
    }
  };

  /* ================= 报表表单（车站/调度/管理员通用；summaryMode=全段汇总） ================= */
  window.ReportForm = {
    components: { ReportSections: window.ReportSections },
    props: {
      stationId: { type: Number, default: null },   // 0=全段汇总；null=使用当前用户站点
      summaryMode: { type: Boolean, default: false }
    },
    template: `
    <div>
      <div class="tool-bar">
        <el-select v-if="canPickStation" v-model="curStation" style="width:150px" filterable @change="loadExisting">
          <el-option v-if="summaryMode" label="全段汇总" :value="0"></el-option>
          <el-option v-for="s in stations" :key="s.id" :label="s.name" :value="s.id"></el-option>
        </el-select>
        <el-date-picker v-model="reportDate" type="date" value-format="YYYY-MM-DD" :clearable="false"
                        placeholder="报表日期" style="width:150px" @change="loadExisting"></el-date-picker>
        <el-radio-group v-model="shift" @change="loadExisting">
          <el-radio-button label="DAY">一班（白班 06–18）</el-radio-button>
          <el-radio-button label="NIGHT">二班（夜班 18–06）</el-radio-button>
        </el-radio-group>
        <el-button plain @click="showPrev">上一班结存</el-button>
        <el-button v-if="summaryMode" plain @click="fillFromStations">按各站数据自动汇总</el-button>
      </div>

      <el-alert v-if="outOfWindow" type="error" :closable="false"
                :title="'只能填报/修改 ' + winFrom + ' 至 ' + winTo + ' 的报表（今天及前后各 1 天）'"
                style="margin-bottom:10px"></el-alert>
      <el-alert v-else-if="recordInfo" type="info" :closable="false" :title="recordInfo" style="margin-bottom:10px"></el-alert>

      <report-sections :sections="sections" :model="data"></report-sections>

      <!-- 底部操作栏：与「关闭」同排（吸底，长表单滚动时始终可见） -->
      <div class="form-footer">
        <el-button type="primary" :loading="saving" :disabled="outOfWindow" @click="save">提 交</el-button>
        <el-button @click="reset">清 空</el-button>
        <el-button @click="closeForm">关 闭</el-button>
      </div>

      <el-dialog v-model="prevDlg.visible" :title="prevDlg.title" width="720px" append-to-body>
        <div v-if="!prevDlg.data" class="muted">上一班次暂无报表数据</div>
        <template v-else>
          <report-sections v-if="prevDlg.balance" :sections="[prevDlg.balance]" :model="prevDlg.data" readonly></report-sections>
          <div v-else class="muted">上一班次没有结存数据</div>
        </template>
        <template #footer><el-button type="primary" @click="prevDlg.visible=false">关 闭</el-button></template>
      </el-dialog>
    </div>`,
    data: function () {
      var h = new Date().getHours();
      var uid = App.state.user.stationId;
      var first = (App.state.stations || []).filter(function (s) { return s.enabled === 1; })[0];
      return {
        curStation: this.stationId !== null ? this.stationId
          : (uid !== null && uid !== undefined ? uid : (first ? first.id : null)),
        reportDate: h < 6 ? App.daysAgo(1) : App.today(),
        shift: (h >= 6 && h < 18) ? 'DAY' : 'NIGHT',
        data: {},
        saving: false,
        recordInfo: '',
        prevDlg: { visible: false, title: '', data: null, balance: null }
      };
    },
    computed: {
      tpl: function () { return App.state.template || {}; },
      canPickStation: function () {
        if (this.stationId !== null) { return false; }
        var r = App.state.user.role;
        return r === 'ADMIN' || r === 'DISPATCH';
      },
      stations: function () { return (App.state.stations || []).filter(function (s) { return s.enabled === 1; }); },
      sections: function () {
        return ((this.tpl.shifts || {})[this.shift] || { sections: [] }).sections || [];
      },
      winFrom: function () { return App.daysAgo(1); },
      winTo: function () { return App.daysAgo(-1); },
      outOfWindow: function () { return this.reportDate < this.winFrom || this.reportDate > this.winTo; }
    },
    watch: {
      shift: function () { this.reset(); this.loadExisting(); },
      reportDate: function () { this.loadExisting(); }
    },
    mounted: function () {
      var t = App.editTarget;
      if (t && (this.stationId === null || t.stationId === this.stationId)) {
        if (t.reportDate) { this.reportDate = t.reportDate; }
        if (t.shift) { this.shift = t.shift; }
      }
      App.editTarget = null;
      this.reset();
      this.loadExisting();
    },
    methods: {
      emptyData: function () {
        var d = {};
        (this.sections || []).forEach(function (sec) {
          if (sec.type === 'matrix') {
            (sec.tables || []).forEach(function (tb) {
              d[ROW_META_PREFIX + tb.key] = tb.defaultRows || 1;
              for (var n = 1; n <= (tb.defaultRows || 1); n++) {
                tb.columns.forEach(function (col) {
                  col.fields.forEach(function (fd) {
                    d[fd.key.replace('{n}', String(n))] = fd.type === 'number' ? 0 : '';
                  });
                });
              }
            });
          } else if (sec.type === 'balance') {
            sec.rows.forEach(function (row) {
              sec.groups.forEach(function (g) {
                g.columns.forEach(function (c) {
                  var key = row.keys[c.key];
                  if (key) { d[key] = c.type === 'number' ? 0 : ''; }
                });
              });
            });
          } else if (sec.type === 'fields') {
            var fill = function (fd) {
              d[fd.key] = fd.type === 'number' ? 0 : '';
            };
            if (sec.groups) {
              sec.groups.forEach(function (g) { g.fields.forEach(fill); });
            } else {
              (sec.fields || []).forEach(fill);
            }
          } else if (sec.type === 'text') {
            d[sec.key] = '';
          }
        });
        return d;
      },
      reset: function () { this.data = this.emptyData(); this.recordInfo = ''; },
      closeForm: function () { this.$emit('close'); },
      targetStation: function () {
        return this.stationId !== null ? this.stationId : this.curStation;
      },
      loadExisting: function () {
        var self = this;
        var sid = this.targetStation();
        if (!this.reportDate || sid === null || sid === undefined) { return; }
        Api.get('/api/reports?from=' + this.reportDate + '&to=' + this.reportDate
          + '&stationId=' + sid + '&shift=' + this.shift)
          .then(function (rows) {
            var row = rows.filter(function (r) { return r.shift === self.shift; })[0];
            if (row) {
              var d = self.emptyData();
              Object.keys(row.data || {}).forEach(function (k) { d[k] = row.data[k]; });
              self.data = d;
              self.recordInfo = '已载入已有记录（最后修改：' + (row.updateBy || '-') + ' '
                + (row.updateTime || '') + '），提交将覆盖';
            } else {
              self.recordInfo = '';
            }
          })
          .catch(function (e) { ElementPlus.ElMessage.error(Api.errMsg(e)); });
      },
      showPrev: function () {
        var self = this;
        var sid = this.targetStation();
        if (sid === 0) {
          ElementPlus.ElMessage.info('全段汇总没有“上一班结存”');
          return;
        }
        Api.get('/api/reports/prev?reportDate=' + this.reportDate + '&shift=' + this.shift + '&stationId=' + sid)
          .then(function (r) {
            var secs = (self.tpl.shifts || {})[r.shift] ? self.tpl.shifts[r.shift].sections : [];
            var bal = secs.filter(function (s) { return s.type === 'balance'; })[0] || null;
            self.prevDlg.title = '上一班结存（' + r.reportDate + ' '
              + (r.shift === 'NIGHT' ? '二班/夜班' : '一班/白班') + '）';
            self.prevDlg.data = r.data;
            self.prevDlg.balance = bal;
            self.prevDlg.visible = true;
          }).catch(function (e) { ElementPlus.ElMessage.error(Api.errMsg(e)); });
      },
      fillFromStations: function () {
        var self = this;
        Api.get('/api/reports?from=' + this.reportDate + '&to=' + this.reportDate + '&shift=' + this.shift)
          .then(function (rows) {
            var sums = {};
            var count = 0;
            rows.forEach(function (r) {
              if (r.stationId === 0) { return; }
              count++;
              Object.keys(r.data || {}).forEach(function (k) {
                if (k === MAX_ROWS_KEY) { return; }
                var v = r.data[k];
                if (typeof v === 'number' || (typeof v === 'string' && v !== '' && !isNaN(Number(v)))) {
                  sums[k] = (sums[k] || 0) + Number(v);
                }
              });
            });
            var d = self.emptyData();
            Object.keys(sums).forEach(function (k) {
              if (typeof d[k] === 'number') { d[k] = sums[k]; }
            });
            self.data = d;
            ElementPlus.ElMessage.success('已按 ' + count + ' 个车站数据汇总，可手工修正后提交');
          }).catch(function (e) { ElementPlus.ElMessage.error(Api.errMsg(e)); });
      },
      save: function () {
        var self = this;
        if (this.outOfWindow) { ElementPlus.ElMessage.error('日期超出可填报范围'); return; }
        this.saving = true;
        var body = { reportDate: this.reportDate, shift: this.shift, data: this.data };
        var sid = this.targetStation();
        if (sid !== null && sid !== undefined) { body.stationId = sid; }
        Api.post('/api/reports', body)
          .then(function () {
            ElementPlus.ElMessage.success('提交成功');
            self.loadExisting();
          })
          .catch(function (e) { ElementPlus.ElMessage.error(Api.errMsg(e)); })
          .finally(function () { self.saving = false; });
      }
    }
  };

  /* ================= 汇总区块渲染（所有“按车站”的部分均为子表格） ================= */
  window.SummarySections = {
    components: { ReportSections: window.ReportSections },
    props: {
      sections: { type: Array, default: function () { return []; } },
      model: { type: Object, required: true },
      sourcesData: { type: Array, default: function () { return []; } },
      readonly: { type: Boolean, default: false }
    },
    template: `
    <div class="rs">
      <template v-for="sec in sections" :key="sec.key">

        <!-- 运输情况：各站一行（只读时跨行合并；修改时按原始行展开以便编辑） -->
        <template v-if="sec.type==='matrix' && hasStations()">
          <div class="rs-title">{{ sec.label }}</div>
          <template v-for="tb in sec.tables" :key="tb.key">
            <div class="rs-subtitle"><span>{{ tb.label }}</span></div>
            <div class="rs-table-wrap">
              <table class="rs-table">
                <thead>
                  <tr>
                    <th class="w-proj">车站</th>
                    <th v-for="fd in flatFields(tb)" :key="fd.key">{{ fd.label }}</th>
                  </tr>
                </thead>
                <tbody>
                  <template v-for="st in sourcesData" :key="st.stationId">
                    <template v-if="readonly">
                      <tr>
                        <td class="w-proj">{{ st.stationName }}</td>
                        <td v-for="fd in flatFields(tb)" :key="fd.key" :class="{'left': fd.type!=='number'}">
                          {{ spanVal(st, tb, fd) }}
                        </td>
                      </tr>
                    </template>
                    <template v-else>
                      <tr v-for="n in rowsOf(st, tb)" :key="st.stationId + '_' + n">
                        <td v-if="n === 1" class="w-proj" :rowspan="rowsOf(st, tb)">{{ st.stationName }}</td>
                        <td v-for="fd in flatFields(tb)" :key="fd.key" :class="{'left': fd.type!=='number'}">
                          <el-input-number v-if="fd.type==='number'"
                                           v-model="st.data[fd.key.replace('{n}', String(n))]"
                                           size="small" :controls="false" :min="0" style="width:100%"></el-input-number>
                          <el-input v-else v-model="st.data[fd.key.replace('{n}', String(n))]" size="small"></el-input>
                        </td>
                      </tr>
                    </template>
                  </template>
                  <tr class="sum-row">
                    <td class="w-proj">全段合计</td>
                    <td v-for="fd in flatFields(tb)" :key="fd.key" :class="{'left': fd.type!=='number'}">
                      {{ fd.type === 'number' ? totalVal(tb, fd) : '-' }}
                    </td>
                  </tr>
                </tbody>
              </table>
            </div>
          </template>
        </template>

        <!-- 结存：结存 / 欠出车 两张表；各站行可编辑，底部全段合计实时计算 -->
        <template v-else-if="sec.type==='balance' && hasStations()">
          <div class="rs-title">{{ sec.label }}</div>
          <template v-for="g in sec.groups" :key="g.label">
            <div class="rs-subtitle"><span>{{ g.label }}</span></div>
            <div class="rs-table-wrap">
              <table class="rs-table rs-table-wide">
                <colgroup>
                  <col style="width:110px">
                  <template v-for="r in rowsFor(sec, g)" :key="r.label">
                    <col style="width:58px">
                    <col v-if="descKey(g, r)" style="width:152px">
                  </template>
                </colgroup>
                <thead>
                  <tr>
                    <th rowspan="2" class="w-proj">车站</th>
                    <th v-for="r in rowsFor(sec, g)" :key="r.label"
                        :colspan="descKey(g, r) ? 2 : 1">{{ r.label }}</th>
                  </tr>
                  <tr>
                    <template v-for="r in rowsFor(sec, g)" :key="r.label">
                      <th class="w-num">车数</th>
                      <th v-if="descKey(g, r)" class="w-text">{{ groupTextLabel(g) }}</th>
                    </template>
                  </tr>
                </thead>
                <tbody>
                  <tr v-for="st in sourcesData" :key="st.stationId">
                    <td class="w-proj">{{ st.stationName }}</td>
                    <template v-for="r in rowsFor(sec, g)" :key="r.label">
                      <td class="w-num">
                        <span v-if="readonly" class="ro">{{ balVal(st, r, g) }}</span>
                        <el-input-number v-else v-model="st.data[r.keys[numKey(g)]]" size="small"
                                         :controls="false" :min="0" style="width:100%"></el-input-number>
                      </td>
                      <td v-if="descKey(g, r)" class="left w-text">
                        <span v-if="readonly" class="ro">{{ descVal(st, r, g) }}</span>
                        <el-input v-else v-model="st.data[descKey(g, r)]" type="textarea" resize="none"
                                  :autosize="{minRows:1,maxRows:4}"></el-input>
                      </td>
                    </template>
                  </tr>
                  <tr class="sum-row">
                    <td class="w-proj">全段合计</td>
                    <template v-for="r in rowsFor(sec, g)" :key="r.label">
                      <td class="w-num">{{ balTotal(sec, r, g) }}</td>
                      <td v-if="descKey(g, r)" class="w-text">-</td>
                    </template>
                  </tr>
                </tbody>
              </table>
            </div>
          </template>
        </template>

        <!-- 文本区块：各站 | 内容；无合计行（文本不做合计） -->
        <template v-else-if="sec.type==='text' && hasStations()">
          <div class="rs-title">{{ sec.label }}</div>
          <div class="rs-table-wrap">
            <table class="rs-table">
              <thead>
                <tr><th class="w-proj">车站</th><th>{{ sec.label }}</th></tr>
              </thead>
              <tbody>
                <tr v-for="st in sourcesData" :key="st.stationId">
                  <td class="w-proj">{{ st.stationName }}</td>
                  <td class="left">
                    <span v-if="readonly" class="ro">{{ val(st, sec.key) }}</span>
                    <el-input v-else v-model="st.data[sec.key]" type="textarea" :rows="sec.rows || 3"></el-input>
                  </td>
                </tr>
              </tbody>
            </table>
          </div>
        </template>

        <!-- 字段区块：各站 | 各字段；底部全段合计实时计算（文本列不做合计） -->
        <template v-else-if="sec.type==='fields' && hasStations()">
          <div class="rs-title">{{ sec.label }}</div>
          <div class="rs-table-wrap">
            <table class="rs-table">
              <thead>
                <template v-if="sec.groups">
                  <tr>
                    <th rowspan="2" class="w-proj">车站</th>
                    <th v-for="g in sec.groups" :key="g.label" :colspan="g.fields.length">{{ g.label }}</th>
                  </tr>
                  <tr>
                    <template v-for="g in sec.groups" :key="g.label">
                      <th v-for="f in g.fields" :key="f.key">{{ f.label }}</th>
                    </template>
                  </tr>
                </template>
                <tr v-else>
                  <th class="w-proj">车站</th>
                  <th v-for="f in sec.fields" :key="f.key">{{ f.label }}</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="st in sourcesData" :key="st.stationId">
                  <td class="w-proj">{{ st.stationName }}</td>
                  <template v-if="sec.groups">
                    <template v-for="g in sec.groups" :key="g.label">
                      <td v-for="f in g.fields" :key="f.key" :class="{'left': f.type!=='number'}">
                        <span v-if="readonly" class="ro">{{ val(st, f.key) }}</span>
                        <el-input v-else-if="f.type==='textarea'" v-model="st.data[f.key]" type="textarea" :rows="f.rows || 2"></el-input>
                        <el-input v-else-if="f.type==='text'" v-model="st.data[f.key]" size="small"></el-input>
                        <el-input-number v-else v-model="st.data[f.key]" size="small" :controls="false"
                                         :min="0" style="width:100%"></el-input-number>
                      </td>
                    </template>
                  </template>
                  <template v-else>
                    <td v-for="f in sec.fields" :key="f.key" :class="{'left': f.type!=='number'}">
                      <span v-if="readonly" class="ro">{{ val(st, f.key) }}</span>
                      <el-input v-else-if="f.type==='textarea'" v-model="st.data[f.key]" type="textarea" :rows="f.rows || 2"></el-input>
                      <el-input v-else-if="f.type==='text'" v-model="st.data[f.key]" size="small"></el-input>
                      <el-input-number v-else v-model="st.data[f.key]" size="small" :controls="false"
                                       :min="0" style="width:100%"></el-input-number>
                    </td>
                  </template>
                </tr>
                <tr class="sum-row">
                  <td class="w-proj">全段合计</td>
                  <template v-if="sec.groups">
                    <template v-for="g in sec.groups" :key="g.label">
                      <td v-for="f in g.fields" :key="f.key">{{ f.type==='number' ? fieldTotal(f) : '-' }}</td>
                    </template>
                  </template>
                  <template v-else>
                    <td v-for="f in sec.fields" :key="f.key">{{ f.type==='number' ? fieldTotal(f) : '-' }}</td>
                  </template>
                </tr>
              </tbody>
            </table>
          </div>
        </template>

        <!-- 无车站数据：只读展示汇总数据（不可在此修改全段汇总） -->
        <report-sections v-else :sections="[sec]" :model="model" readonly></report-sections>
      </template>
    </div>`,
    methods: {
      hasStations: function () {
        return this.sourcesData && this.sourcesData.length > 0;
      },
      val: function (st, key) {
        var v = st.data ? st.data[key] : null;
        if (v === undefined || v === null || v === '') { return '-'; }
        return v;
      },
      flatFields: function (tb) {
        var out = [];
        (tb.columns || []).forEach(function (c) {
          (c.fields || []).forEach(function (f) { out.push(f); });
        });
        return out;
      },
      /** 某站在该运输表的行数（各站自己的 _rows_xx） */
      rowsOf: function (st, tb) {
        var n = st.data ? Number(st.data['_rows_' + tb.key]) : 0;
        if (!n || n < 1) { n = 1; }
        return Math.min(n, 99);
      },
      /** 只读视图：某站某列跨行合并（数值求和、文本以「、」连接） */
      spanVal: function (st, tb, fd) {
        var n = this.rowsOf(st, tb);
        var total = 0;
        var texts = [];
        var isNum = fd.type === 'number';
        for (var i = 1; i <= n; i++) {
          var v = st.data ? st.data[fd.key.replace('{n}', String(i))] : null;
          if (v === undefined || v === null || v === '') { continue; }
          if (isNum) { total += Number(v) || 0; }
          else if (texts.indexOf(String(v)) < 0) { texts.push(String(v)); }
        }
        if (isNum) { return total; }
        return texts.length ? texts.join('、') : '-';
      },
      /** 全段合计（运输表）：所有车站、所有行求和 */
      totalVal: function (tb, fd) {
        if (fd.type !== 'number') { return '-'; }
        var total = 0;
        this.sourcesData.forEach(function (st) {
          var rows = st.data ? Number(st.data['_rows_' + tb.key]) : 1;
          rows = (!rows || rows < 1) ? 1 : Math.min(rows, 99);
          for (var i = 1; i <= rows; i++) {
            var x = st.data ? st.data[fd.key.replace('{n}', String(i))] : null;
            if (x !== undefined && x !== null && x !== '') { total += Number(x) || 0; }
          }
        });
        return total;
      },
      /** 结存分组内应展示的行（合计只在欠出车组、机车只在结存组） */
      rowsFor: function (sec, g) {
        var numCol = (g.columns || []).filter(function (c) { return c.type === 'number'; })[0];
        if (!numCol) { return sec.rows || []; }
        return (sec.rows || []).filter(function (r) { return r.keys && r.keys[numCol.key]; });
      },
      numKey: function (g) {
        var c = (g.columns || []).filter(function (x) { return x.type === 'number'; })[0];
        return c ? c.key : null;
      },
      balVal: function (st, row, g) {
        var key = this.numKey(g);
        if (!key) { return '-'; }
        var v = st.data ? st.data[row.keys[key]] : null;
        if (v === undefined || v === null || v === '') { return 0; }
        return v;
      },
      balTotal: function (sec, row, g) {
        var self = this;
        var total = 0;
        this.sourcesData.forEach(function (st) { total += Number(self.balVal(st, row, g)) || 0; });
        return total;
      },
      /** 该组该项目的文本字段 key（如结存品类、欠出车原因；机车/合计可能为空） */
      descKey: function (g, r) {
        var txtCol = (g.columns || []).filter(function (c) { return c.type === 'text'; })[0];
        if (!txtCol || !r.keys) { return null; }
        return r.keys[txtCol.key] || null;
      },
      groupTextLabel: function (g) {
        var txtCol = (g.columns || []).filter(function (c) { return c.type === 'text'; })[0];
        return txtCol ? txtCol.label : '';
      },
      descVal: function (st, r, g) {
        var key = this.descKey(g, r);
        if (!key || !st.data) { return '-'; }
        var v = st.data[key];
        if (v === undefined || v === null || String(v).trim() === '') { return '-'; }
        return v;
      },
      /** 自动合计：某数值字段在各站之和 */
      fieldTotal: function (f) {
        var total = 0;
        this.sourcesData.forEach(function (st) {
          var v = st.data ? st.data[f.key] : null;
          if (v !== undefined && v !== null && v !== '') { total += Number(v) || 0; }
        });
        return total;
      }
    }
  };

  /* ================= 全段汇总报表（独立数据源，默认自动汇总、只读） ================= */
  window.SummaryEntry = {
    components: { ReportSections: window.ReportSections, SummarySections: window.SummarySections },
    template: `
    <div class="page-card">
      <div class="tool-bar">
        <span style="font-weight:600">全段汇总报表</span>
        <div class="spacer"></div>
        <el-date-picker v-model="date" type="date" value-format="YYYY-MM-DD" :clearable="false"
                        :disabled="editMode"
                        placeholder="日期" style="width:150px" @change="reload"></el-date-picker>
        <el-radio-group v-model="shift" :disabled="dayView || editMode" @change="reload">
          <el-radio-button label="DAY">一班（白班06-18）</el-radio-button>
          <el-radio-button label="NIGHT">二班（夜班18-06）</el-radio-button>
        </el-radio-group>
        <el-button :disabled="editMode" @click="toggleDay">{{ dayView ? '单班显示' : '按日显示' }}</el-button>
        <el-button v-if="editMode" @click="autoAggregate">按各站数据自动汇总</el-button>
        <el-button v-if="!editMode" @click="exportExcel">导 出</el-button>
        <el-button v-if="!editMode" type="primary" plain :disabled="dayView" @click="startEdit">修 改</el-button>
        <template v-if="editMode">
          <el-button @click="cancelEdit">取 消</el-button>
          <el-button type="primary" :loading="saving" @click="save">提 交</el-button>
        </template>
      </div>

      <!-- 车站数据变更提示（浅黄色，最多显示最近 3 条） -->
      <div v-if="alerts.length" class="alert-bar">
        <span class="muted">共 {{ alerts.length }} 条数据变更提示<template v-if="alerts.length > 3">（显示最近 3 条）</template></span>
        <el-button size="small" plain @click="clearAlerts">清空全部提示</el-button>
      </div>
      <div class="summary-alert" v-for="(a, i) in visibleAlerts" :key="a.key">
        <el-alert type="warning" :closable="true" :title="a.text" @close="closeAlert(i)"></el-alert>
      </div>

      <el-alert v-if="editMode" type="info" :closable="false"
                :title="'修改各站数据：直接在各站行修改，底部「全段合计」自动同步；提交后写回对应车站报表（全段汇总行不可直接修改）'"
                style="margin-bottom:10px"></el-alert>

      <!-- 按日显示：一班、二班同页分块（不整合数据） -->
      <template v-if="dayView">
        <div class="rs-title" style="margin-top:10px">一班（白班 06:00–18:00） · 当日 18:00 结存</div>
        <div class="summary-meta">
          <span>数据来源（{{ dayMeta.count || 0 }} 站）：</span>
          <span v-if="!dayMeta.sources || !dayMeta.sources.length" class="muted">暂无车站上报</span>
          <span class="src-chip clickable" v-for="s in dayMeta.sources" :key="'d' + s.stationId"
                :class="{'alerted': isAlerted(s.stationId, 'DAY')}"
                title="点击查看该站来源报表" @click="openSource(s, 'DAY')">
            {{ s.stationName }}<i v-if="s.updateTime">{{ s.updateTime.substring(11, 16) }}</i>
          </span>
        </div>
        <summary-sections :sections="daySections" :model="dayModel"
                          :sources-data="daySourcesData" readonly></summary-sections>

        <div class="rs-title">二班（夜班 18:00–次日 06:00） · 次日 6:00 结存</div>
        <div class="summary-meta">
          <span>数据来源（{{ nightMeta.count || 0 }} 站）：</span>
          <span v-if="!nightMeta.sources || !nightMeta.sources.length" class="muted">暂无车站上报</span>
          <span class="src-chip clickable" v-for="s in nightMeta.sources" :key="'n' + s.stationId"
                :class="{'alerted': isAlerted(s.stationId, 'NIGHT')}"
                title="点击查看该站来源报表" @click="openSource(s, 'NIGHT')">
            {{ s.stationName }}<i v-if="s.updateTime">{{ s.updateTime.substring(11, 16) }}</i>
          </span>
        </div>
        <summary-sections :sections="nightSections" :model="nightModel"
                          :sources-data="nightSourcesData" readonly></summary-sections>
      </template>

      <!-- 单班显示 -->
      <template v-else>
        <div class="summary-meta">
          <span>数据来源（{{ meta.count || 0 }} 站）：</span>
          <span v-if="!meta.sources || !meta.sources.length" class="muted">暂无车站上报</span>
          <span class="src-chip clickable" v-for="s in meta.sources" :key="'s' + s.stationId"
                :class="{'alerted': isAlerted(s.stationId, shift)}"
                title="点击查看该站来源报表" @click="openSource(s, shift)">
            {{ s.stationName }}<i v-if="s.updateTime">{{ s.updateTime.substring(11, 16) }}</i>
          </span>
        </div>
        <div class="summary-meta" style="padding-top:0">
          <span>显示：<b>按各站数据自动汇总</b><template v-if="editMode">（修改中，提交后写回各站报表）</template></span>
        </div>
        <!-- 各站数据始终按子表格展示；修改模式直接编辑各站行，全段合计自动同步 -->
        <summary-sections :sections="sections" :model="viewData"
                          :sources-data="editMode ? editSources : sourcesData"
                          :readonly="!editMode"></summary-sections>
      </template>

      <!-- 来源报表（点击数据来源查看，高亮部分为该站本次变更的数据） -->
      <el-dialog v-model="srcDlg.visible" :title="srcDlg.title" width="94%" top="3vh">
        <div class="summary-meta">
          <span>来源车站：<b>{{ srcDlg.stationName }}</b></span>
          <span>上报时间：<b>{{ srcDlg.updateTime || '-' }}</b></span>
          <span class="muted">高亮部分为该站本次变更的数据</span>
        </div>
        <report-sections :sections="srcDlg.sections" :model="srcDlg.data" readonly
                         highlight :highlight-keys="srcDlg.changedKeys"></report-sections>
        <template #footer><el-button type="primary" @click="srcDlg.visible=false">关 闭</el-button></template>
      </el-dialog>
    </div>`,
    data: function () {
      return {
        date: App.today(),
        shift: 'DAY',
        editMode: false,
        saving: false,
        dayView: false,
        autoData: {},
        viewData: {},
        sourcesData: [],
        editSources: [],
        origSources: [],
        daySourcesData: [],
        nightSourcesData: [],
        meta: { names: '', count: 0 },
        dayModel: {}, nightModel: {},
        dayMeta: {}, nightMeta: {},
        alerts: [],
        srcDlg: { visible: false, title: '', stationName: '', updateTime: '', sections: [], data: {}, changedKeys: [] },
        lastPoll: '',
        timer: null
      };
    },
    computed: {
      tpl: function () { return App.state.template || {}; },
      /** 最多显示最近 3 条；关闭一条后由下一条（相对最新）补上 */
      visibleAlerts: function () { return this.alerts.slice(0, 3); },
      sections: function () { return ((this.tpl.shifts || {})[this.shift] || { sections: [] }).sections || []; },
      daySections: function () { return ((this.tpl.shifts || {}).DAY || { sections: [] }).sections || []; },
      nightSections: function () { return ((this.tpl.shifts || {}).NIGHT || { sections: [] }).sections || []; }
    },
    mounted: function () {
      this.lastPoll = this.loadLastPoll();
      this.alerts = this.loadAlerts();
      this.reload();
      var self = this;
      this.timer = setInterval(function () { self.pollChanges(); }, 5000);
      // 切回本页/窗口获得焦点时立即检查一次（后台标签页定时器会被浏览器节流）
      this.onVisible = function () {
        if (document.visibilityState === 'visible') { self.pollChanges(); }
      };
      document.addEventListener('visibilitychange', this.onVisible);
      window.addEventListener('focus', this.onVisible);
    },
    beforeUnmount: function () {
      if (this.timer) { clearInterval(this.timer); }
      if (this.onVisible) {
        document.removeEventListener('visibilitychange', this.onVisible);
        window.removeEventListener('focus', this.onVisible);
      }
    },
    methods: {
      fmtTime: function (d) {
        var p = function (n) { return (n < 10 ? '0' : '') + n; };
        return d.getFullYear() + '-' + p(d.getMonth() + 1) + '-' + p(d.getDate()) + ' '
          + p(d.getHours()) + ':' + p(d.getMinutes()) + ':' + p(d.getSeconds());
      },
      /**
       * 检查起点：沿用上次检查时间（同一会话内跨页面导航也能发现之前的修改）；
       * 首次进入回看 30 分钟，超过 24 小时的记录重置。
       */
      loadLastPoll: function () {
        var saved = null;
        try { saved = sessionStorage.getItem('depot.summary.lastPoll'); } catch (e) { saved = null; }
        if (saved) {
          var t = new Date(saved.replace(' ', 'T')).getTime();
          if (!isNaN(t) && (Date.now() - t) < 24 * 3600 * 1000) {
            return saved;
          }
        }
        return this.fmtTime(new Date(Date.now() - 30 * 60 * 1000));
      },
      saveLastPoll: function (v) {
        this.lastPoll = v;
        try { sessionStorage.setItem('depot.summary.lastPoll', v); } catch (e) { /* ignore */ }
      },
      /** 浅黄色提示在同一标签页内跨页面导航保留（按登录账号区分，退出后清除） */
      loadAlerts: function () {
        try {
          var s = sessionStorage.getItem('depot.summary.alerts');
          if (!s) { return []; }
          var box = JSON.parse(s);
          if (!box || box.user !== App.state.user.username || !Array.isArray(box.list)) { return []; }
          return box.list.filter(function (a) { return a && a.key && a.text; }).slice(0, 30);
        } catch (e) { return []; }
      },
      saveAlerts: function () {
        try {
          sessionStorage.setItem('depot.summary.alerts', JSON.stringify({
            user: App.state.user.username, list: this.alerts
          }));
        } catch (e) { /* ignore */ }
      },
      clearAlerts: function () { this.alerts = []; this.saveAlerts(); },
      metaOf: function (v) {
        var names = (v.sources || []).map(function (s) { return s.stationName; }).join('、');
        return {
          names: names,
          sources: v.sources || [],
          count: v.stationCount || 0
        };
      },
      reload: function () {
        var self = this;
        this.editMode = false;
        if (this.dayView) {
          Api.get('/api/summary/view?date=' + this.date + '&shift=DAY').then(function (v) {
            // 按日显示 = 单班视图的一班、二班报表原样上下拼接
            self.dayModel = v.autoData || {};
            self.daySourcesData = v.sourcesData || [];
            self.dayMeta = self.metaOf(v);
          }).catch(function (e) { ElementPlus.ElMessage.error(Api.errMsg(e)); });
          Api.get('/api/summary/view?date=' + this.date + '&shift=NIGHT').then(function (v) {
            self.nightModel = v.autoData || {};
            self.nightSourcesData = v.sourcesData || [];
            self.nightMeta = self.metaOf(v);
          }).catch(function (e) { ElementPlus.ElMessage.error(Api.errMsg(e)); });
          return;
        }
        Api.get('/api/summary/view?date=' + this.date + '&shift=' + this.shift).then(function (v) {
          self.autoData = v.autoData || {};
          self.sourcesData = v.sourcesData || [];
          self.viewData = self.clone(v.autoData || {});
          self.meta = self.metaOf(v);
        }).catch(function (e) { ElementPlus.ElMessage.error(Api.errMsg(e)); });
      },
      toggleDay: function () {
        this.dayView = !this.dayView;
        this.editMode = false;
        this.reload();
      },
      clone: function (o) { return JSON.parse(JSON.stringify(o || {})); },
      startEdit: function () {
        if (!this.sourcesData || !this.sourcesData.length) {
          ElementPlus.ElMessage.info('当前班次暂无车站数据可修改');
          return;
        }
        this.editSources = this.clone(this.sourcesData);
        this.origSources = this.clone(this.sourcesData);
        this.editMode = true;
      },
      cancelEdit: function () {
        this.editMode = false;
        this.editSources = [];
        this.origSources = [];
      },
      /** 修改状态下重新载入各站最新数据（放弃未提交修改） */
      autoAggregate: function () {
        var self = this;
        Api.get('/api/summary/view?date=' + this.date + '&shift=' + this.shift).then(function (v) {
          self.sourcesData = v.sourcesData || [];
          self.editSources = self.clone(v.sourcesData || []);
          self.origSources = self.clone(v.sourcesData || []);
          self.meta = self.metaOf(v);
          ElementPlus.ElMessage.success('已重新载入各站最新数据，未提交的修改已放弃');
        }).catch(function (e) { ElementPlus.ElMessage.error(Api.errMsg(e)); });
      },
      exportExcel: function () {
        var q = '?from=' + this.date + '&to=' + this.date;
        if (!this.dayView) { q += '&shift=' + this.shift; }
        window.open('/api/summary/export' + q, '_blank');
      },
      save: function () {
        var self = this;
        if (this.date < App.daysAgo(1) || this.date > App.daysAgo(-1)) {
          ElementPlus.ElMessage.error('只能修改今天及前后 1 天的报表');
          return;
        }
        var changed = [];
        this.editSources.forEach(function (st, i) {
          var orig = self.origSources[i];
          if (!orig || JSON.stringify(st.data) !== JSON.stringify(orig.data)) {
            changed.push(st);
          }
        });
        if (!changed.length) {
          this.editMode = false;
          this.editSources = [];
          this.origSources = [];
          ElementPlus.ElMessage.info('没有修改内容');
          return;
        }
        this.saving = true;
        var chain = Promise.resolve();
        changed.forEach(function (st) {
          chain = chain.then(function () {
            return Api.post('/api/reports', {
              stationId: st.stationId, reportDate: self.date, shift: self.shift, data: st.data
            });
          });
        });
        chain.then(function () {
            ElementPlus.ElMessage.success('已保存 ' + changed.length + ' 个车站的修改');
            self.editMode = false;
            self.editSources = [];
            self.origSources = [];
            self.reload();
          })
          .catch(function (e) { ElementPlus.ElMessage.error(Api.errMsg(e)); })
          .finally(function () { self.saving = false; });
      },
      /** 车站上传/修改报表后，页面内新增浅黄色提示（按日显示时同时监测两个班次） */
      pollChanges: function () {
        var self = this;
        // 始终监测两个班次：即使当前显示的是另一个班次，也能提示“某站报表已修改”。
        // 两个请求共用同一个检查起点，全部返回后再推进游标，避免并发响应互相“吞掉”提示。
        var since = this.lastPoll;
        var shifts = ['DAY', 'NIGHT'];
        var tasks = shifts.map(function (sh) {
          return Api.get('/api/summary/changes?date=' + self.date + '&shift=' + sh
            + '&since=' + encodeURIComponent(since))
            .then(function (list) { return { shift: sh, list: list || [] }; })
            .catch(function () { return { shift: sh, list: [] }; });
        });
        Promise.all(tasks).then(function (results) {
          var latest = since;
          var changed = false;
          results.forEach(function (r) {
            r.list.forEach(function (c) {
              if (!c.updateTime || c.updateTime <= since) { return; }
              var key = r.shift + '_' + c.stationId + '_' + c.updateTime;
              var dup = self.alerts.some(function (a) { return a.key === key; });
              if (!dup) {
                self.alerts.unshift({
                  key: key,
                  stationId: c.stationId,
                  shift: r.shift,
                  text: c.stationName + ' 于 ' + c.updateTime.substring(11, 16)
                    + ' 上传/修改了' + (r.shift === 'NIGHT' ? '二班' : '一班') + '报表'
                });
              }
              if (c.updateTime > latest) { latest = c.updateTime; }
              changed = true;
            });
          });
          if (!changed) { return; }
          if (self.alerts.length > 30) { self.alerts = self.alerts.slice(0, 30); }
          self.saveAlerts();
          self.saveLastPoll(latest);
          // 非编辑状态下跟随各站实时数据刷新（编辑中不覆盖用户正在填写的内容）
          if (!self.editMode) { self.reload(); }
        });
      },
      /** 点击来源车站：展示该站来源报表并高亮本次变更的数据 */
      openSource: function (s, sh) {
        var self = this;
        Api.get('/api/reports?from=' + this.date + '&to=' + this.date
          + '&stationId=' + s.stationId + '&shift=' + sh)
          .then(function (rows) {
            var row = rows[0];
            if (!row) {
              ElementPlus.ElMessage.info('该站在此时段没有报表记录');
              return;
            }
            self.srcDlg.title = '来源报表 - ' + row.stationName + ' ' + row.reportDate
              + ' ' + (sh === 'NIGHT' ? '二班（夜班）' : '一班（白班）');
            self.srcDlg.stationName = row.stationName;
            self.srcDlg.updateTime = row.updateTime;
            self.srcDlg.sections = ((self.tpl.shifts || {})[sh] || { sections: [] }).sections || [];
            self.srcDlg.data = row.data || {};
            self.srcDlg.changedKeys = row.changedKeys || [];
            self.srcDlg.visible = true;
          })
          .catch(function (e) { ElementPlus.ElMessage.error(Api.errMsg(e)); });
      },
      closeAlert: function (i) { this.alerts.splice(i, 1); this.saveAlerts(); },
      /** 该车站当前是否有未关闭的变更提示（有则来源标签高亮，不限班次） */
      isAlerted: function (stationId, shift) {
        for (var i = 0; i < this.alerts.length; i++) {
          if (this.alerts[i].stationId === stationId) { return true; }
        }
        return false;
      }
    }
  };

  /* ================= 报表查询（含报表录入入口） ================= */
  window.ReportQuery = {
    components: { ReportSections: window.ReportSections, ReportForm: window.ReportForm },
    template: `
    <div class="page-card">
      <el-tabs v-model="tab" @tab-click="query">
        <el-tab-pane label="在线数据（近1年）" name="online"></el-tab-pane>
        <el-tab-pane label="归档数据（1年前）" name="archive" v-if="canSeeArchive"></el-tab-pane>
      </el-tabs>

      <div class="tool-bar">
        <el-date-picker v-model="from" type="date" value-format="YYYY-MM-DD" style="width:140px" placeholder="开始日期"></el-date-picker>
        <span class="muted">至</span>
        <el-date-picker v-model="to" type="date" value-format="YYYY-MM-DD" style="width:140px" placeholder="结束日期"></el-date-picker>
        <el-select v-model="stationId" style="width:160px" placeholder="车站" v-if="!isStation" clearable filterable>
          <el-option v-for="s in stations" :key="s.id" :label="s.name" :value="s.id"></el-option>
        </el-select>
        <el-select v-model="shift" style="width:150px" placeholder="班次" clearable>
          <el-option label="一班（白班）" value="DAY"></el-option>
          <el-option label="二班（夜班）" value="NIGHT"></el-option>
        </el-select>
        <el-button type="primary" @click="query">查 询</el-button>
        <div class="spacer"></div>
        <el-button type="primary" @click="openEntry()">填写或修改报表数据</el-button>
        <el-button @click="exportExcel('DETAIL')">导出明细</el-button>
        <el-button @click="exportExcel('SUMMARY')">导出汇总</el-button>
      </div>

      <el-table :data="rows" border stripe size="small" v-loading="loading" max-height="520">
        <el-table-column prop="stationName" label="车站" width="120" fixed></el-table-column>
        <el-table-column prop="reportDate" label="日期" width="105"></el-table-column>
        <el-table-column label="班次" width="110">
          <template #default="s">{{ s.row.shift==='NIGHT' ? '二班(夜)' : '一班(白)' }}</template>
        </el-table-column>
        <el-table-column label="欠出车合计" width="105" align="right">
          <template #default="s">{{ num(s.row, 'qsum', 'qsum1') }}</template>
        </el-table-column>
        <el-table-column label="欠配车合计" width="105" align="right">
          <template #default="s">{{ num(s.row, 'qep', 'qep1') }}</template>
        </el-table-column>
        <el-table-column label="承认车" width="90" align="right">
          <template #default="s">{{ num(s.row, 'crc', 'crc1') }}</template>
        </el-table-column>
        <el-table-column label="装车" width="80" align="right">
          <template #default="s">{{ num(s.row, 'zc', 'zc1') }}</template>
        </el-table-column>
        <el-table-column label="卸车" width="80" align="right">
          <template #default="s">{{ num(s.row, 'xc', 'xc1') }}</template>
        </el-table-column>
        <el-table-column prop="updateBy" label="修改人" width="95">
          <template #default="s">{{ s.row.updateBy || '-' }}</template>
        </el-table-column>
        <el-table-column prop="updateTime" label="修改时间" width="150">
          <template #default="s">{{ s.row.updateTime || '-' }}</template>
        </el-table-column>
        <el-table-column label="操作" width="280" fixed="right" class-name="cell-btns">
          <template #default="s">
            <el-button size="small" @click="view(s.row)">查看</el-button>
            <el-button size="small" plain @click="exportOne(s.row)">导出</el-button>
            <el-button v-if="canEdit && tab==='online'" size="small" type="primary" plain @click="openEntry(s.row)">修改</el-button>
            <el-button v-if="canDelete(s.row)" size="small" type="danger" plain @click="del(s.row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
      <div class="muted" style="margin-top:10px">共 {{ rows.length }} 条记录；查询范围最长 400 天</div>

      <!-- 报表录入 / 修改 -->
      <el-dialog v-model="entryDlg.visible" :title="entryTitle" width="96%" top="2vh" :close-on-click-modal="false">
        <report-form v-if="entryDlg.visible" :key="entryDlg.key" :station-id="entryDlg.stationId"
                     @close="entryDlg.visible=false"></report-form>
      </el-dialog>

      <!-- 查看详情 -->
      <el-dialog v-model="viewDlg.visible" :title="viewDlg.title" width="96%" top="3vh">
        <report-sections :sections="viewDlg.sections" :model="viewDlg.data" readonly></report-sections>
        <template #footer><el-button type="primary" @click="viewDlg.visible=false">关 闭</el-button></template>
      </el-dialog>
    </div>`,
    data: function () {
      return {
        tab: 'online', from: App.daysAgo(7), to: App.today(), stationId: null, shift: null,
        rows: [], loading: false,
        entryDlg: { visible: false, stationId: null, key: 0, title: '' },
        viewDlg: { visible: false, title: '', sections: [], data: {} }
      };
    },
    computed: {
      tpl: function () { return App.state.template || {}; },
      stations: function () { return App.state.stations || []; },
      isStation: function () { return App.state.user.role === 'STATION'; },
      isAdmin: function () { return App.state.user.role === 'ADMIN'; },
      canEdit: function () {
        var r = App.state.user.role;
        return r === 'ADMIN' || r === 'DISPATCH';
      },
      canSeeArchive: function () {
        return this.isAdmin || (App.state.settings && App.state.settings.archiveVisibleToStation);
      },
      entryTitle: function () {
        if (this.entryDlg.stationId === 0) { return '全段汇总报表'; }
        var s = this.stations.filter(function (x) { return x.id === this.entryDlg.stationId; }.bind(this));
        return '填写或修改报表数据' + (s.length ? ' - ' + s[0].name : '');
      }
    },
    mounted: function () { this.query(); },
    methods: {
      num: function (row, dayKey, nightKey) {
        var v = row.data ? row.data[row.shift === 'NIGHT' ? nightKey : dayKey] : 0;
        return (v === undefined || v === null || v === '') ? '-' : v;
      },
      /** 删除权限：管理员全部；车站仅本站“当班 + 下一日”（0–6 点含前一日夜班） */
      canDelete: function (row) {
        if (this.tab !== 'online') { return false; }
        if (this.isAdmin) { return true; }
        if (!this.isStation) { return false; }
        if (row.stationId !== App.state.user.stationId) { return false; }
        var today = App.today();
        var tomorrow = App.daysAgo(-1);
        if (row.reportDate === today || row.reportDate === tomorrow) { return true; }
        var h = new Date().getHours();
        return h < 6 && row.reportDate === App.daysAgo(1);
      },
      exportOne: function (row) {
        window.open('/api/reports/' + row.id + '/export' + (this.tab === 'archive' ? '?archive=true' : ''), '_blank');
      },
      query: function () {
        var self = this;
        this.loading = true;
        var q = '?from=' + (this.from || '') + '&to=' + (this.to || '')
          + (this.stationId !== null && this.stationId !== '' ? '&stationId=' + this.stationId : '')
          + (this.shift ? '&shift=' + this.shift : '')
          + (this.tab === 'archive' ? '&archive=true' : '');
        Api.get('/api/reports' + q)
          .then(function (d) { self.rows = d; })
          .catch(function (e) { ElementPlus.ElMessage.error(Api.errMsg(e)); })
          .finally(function () { self.loading = false; });
      },
      openEntry: function (row) {
        var sid;
        if (row) {
          sid = row.stationId;
        } else if (this.isStation) {
          sid = App.state.user.stationId;
        } else {
          sid = null;   // 调度/管理员：表单内自带车站选择
        }
        this.entryDlg.stationId = sid;
        this.entryDlg.key = Date.now();   // 强制重建表单，带出目标日期/班次
        App.editTarget = row
          ? { stationId: row.stationId, reportDate: row.reportDate, shift: row.shift }
          : null;
        this.entryDlg.visible = true;
      },
      view: function (row) {
        var secs = (this.tpl.shifts || {})[row.shift] ? this.tpl.shifts[row.shift].sections : [];
        this.viewDlg.title = row.stationName + ' ' + row.reportDate + ' '
          + (row.shift === 'NIGHT' ? '二班（夜班）' : '一班（白班）');
        this.viewDlg.sections = secs;
        this.viewDlg.data = row.data || {};
        this.viewDlg.visible = true;
      },
      exportExcel: function (mode) {
        var q = '?from=' + (this.from || '') + '&to=' + (this.to || '')
          + (this.stationId !== null && this.stationId !== '' ? '&stationId=' + this.stationId : '')
          + (this.shift ? '&shift=' + this.shift : '')
          + (this.tab === 'archive' ? '&archive=true' : '')
          + '&mode=' + mode;
        window.open('/api/reports/export' + q, '_blank');
      },
      del: function (row) {
        var self = this;
        ElementPlus.ElMessageBox.confirm('确认删除 ' + row.stationName + ' ' + row.reportDate
          + (row.shift === 'NIGHT' ? ' 二班' : ' 一班') + ' 的报表记录？', '删除确认', { type: 'warning' })
          .then(function () {
            return Api.del('/api/reports/' + row.id + (self.tab === 'archive' ? '?archive=true' : ''));
          })
          .then(function () { ElementPlus.ElMessage.success('已删除'); self.query(); })
          .catch(function (e) { if (e !== 'cancel') ElementPlus.ElMessage.error(Api.errMsg(e)); });
      }
    }
  };

  /* ================= 全段汇总报表查询（独立查询池） ================= */
  window.SummaryQuery = {
    components: { ReportSections: window.ReportSections },
    template: `
    <div class="page-card">
      <div class="tool-bar">
        <span style="font-weight:600">全段汇总查询</span>
        <span class="carry-tip">（独立统计，不含各站明细）</span>
        <div class="spacer"></div>
        <el-date-picker v-model="from" type="date" value-format="YYYY-MM-DD" style="width:140px" placeholder="开始日期"></el-date-picker>
        <span class="muted">至</span>
        <el-date-picker v-model="to" type="date" value-format="YYYY-MM-DD" style="width:140px" placeholder="结束日期"></el-date-picker>
        <el-select v-model="shift" style="width:150px" placeholder="班次" clearable>
          <el-option label="一班（白班）" value="DAY"></el-option>
          <el-option label="二班（夜班）" value="NIGHT"></el-option>
        </el-select>
        <el-button type="primary" @click="query">查 询</el-button>
        <el-button @click="exportRange">导出结果</el-button>
      </div>

      <el-table :data="rows" border stripe size="small" v-loading="loading" max-height="560">
        <el-table-column prop="reportDate" label="日期" width="110" fixed></el-table-column>
        <el-table-column label="班次" width="110">
          <template #default="s">{{ s.row.shift==='NIGHT' ? '二班(夜)' : '一班(白)' }}</template>
        </el-table-column>
        <el-table-column label="数据来源" width="120" align="center">
          <template #default="s">
            <el-tooltip placement="top" :content="sourceNames(s.row)">
              <span>{{ s.row.stationCount }} 站</span>
            </el-tooltip>
          </template>
        </el-table-column>
        <el-table-column label="欠出车合计" width="110" align="right">
          <template #default="s">{{ num(s.row, s.row.shift==='NIGHT' ? 'qsum1' : 'qsum') }}</template>
        </el-table-column>
        <el-table-column label="欠配车合计" width="110" align="right">
          <template #default="s">{{ num(s.row, s.row.shift==='NIGHT' ? 'qep1' : 'qep') }}</template>
        </el-table-column>
        <el-table-column label="承认车" width="95" align="right">
          <template #default="s">{{ num(s.row, s.row.shift==='NIGHT' ? 'crc1' : 'crc') }}</template>
        </el-table-column>
        <el-table-column label="装车" width="85" align="right">
          <template #default="s">{{ num(s.row, s.row.shift==='NIGHT' ? 'zc1' : 'zc') }}</template>
        </el-table-column>
        <el-table-column label="卸车" width="85" align="right">
          <template #default="s">{{ num(s.row, s.row.shift==='NIGHT' ? 'xc1' : 'xc') }}</template>
        </el-table-column>
        <el-table-column label="类型" width="110" align="center">
          <template #default="s">
            <el-tag v-if="s.row.manual" size="small" type="warning">手工汇总</el-tag>
            <el-tag v-else size="small" type="info">自动汇总</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="updateBy" label="修改人" width="95">
          <template #default="s">{{ s.row.updateBy || '-' }}</template>
        </el-table-column>
        <el-table-column prop="updateTime" label="修改时间" width="150">
          <template #default="s">{{ s.row.updateTime || '-' }}</template>
        </el-table-column>
        <el-table-column label="操作" width="150" fixed="right" class-name="cell-btns">
          <template #default="s">
            <el-button size="small" @click="view(s.row)">查看</el-button>
            <el-button size="small" plain @click="exportOne(s.row)">导出</el-button>
          </template>
        </el-table-column>
      </el-table>
      <div class="muted" style="margin-top:10px">共 {{ rows.length }} 条（区间最长 92 天）；「数据来源」鼠标悬停可看车站清单</div>

      <el-dialog v-model="viewDlg.visible" :title="viewDlg.title" width="96%" top="3vh">
        <div class="summary-meta">
          <span>数据来源（{{ viewDlg.row.stationCount }} 站）：</span>
          <span class="src-chip" v-for="s in (viewDlg.row.sources || [])" :key="s.stationId">
            {{ s.stationName }}<i v-if="s.updateTime">{{ s.updateTime.substring(11, 16) }}</i>
          </span>
        </div>
        <report-sections :sections="viewDlg.sections" :model="viewDlg.row.data || {}" readonly></report-sections>
        <template #footer><el-button type="primary" @click="viewDlg.visible=false">关 闭</el-button></template>
      </el-dialog>
    </div>`,
    data: function () {
      return {
        from: App.daysAgo(7), to: App.today(), shift: '',
        rows: [], loading: false,
        viewDlg: { visible: false, title: '', row: {}, sections: [] }
      };
    },
    computed: {
      tpl: function () { return App.state.template || {}; }
    },
    mounted: function () { this.query(); },
    methods: {
      num: function (row, key) {
        var v = row.data ? row.data[key] : null;
        return (v === undefined || v === null || v === '') ? '-' : v;
      },
      sourceNames: function (row) {
        if (!row.sources || !row.sources.length) { return '暂无车站上报'; }
        return row.sources.map(function (s) { return s.stationName; }).join('、');
      },
      query: function () {
        var self = this;
        this.loading = true;
        Api.get('/api/summary/query?from=' + (this.from || '') + '&to=' + (this.to || '')
          + (this.shift ? '&shift=' + this.shift : ''))
          .then(function (d) { self.rows = d; })
          .catch(function (e) { ElementPlus.ElMessage.error(Api.errMsg(e)); })
          .finally(function () { self.loading = false; });
      },
      view: function (row) {
        var secs = (this.tpl.shifts || {})[row.shift] ? this.tpl.shifts[row.shift].sections : [];
        this.viewDlg.row = row;
        this.viewDlg.sections = secs;
        this.viewDlg.title = '全段汇总 ' + row.reportDate + ' '
          + (row.shift === 'NIGHT' ? '二班（夜班）' : '一班（白班）');
        this.viewDlg.visible = true;
      },
      exportOne: function (row) {
        window.open('/api/summary/export?from=' + row.reportDate + '&to=' + row.reportDate + '&shift=' + row.shift, '_blank');
      },
      exportRange: function () {
        window.open('/api/summary/export?from=' + (this.from || '') + '&to=' + (this.to || '')
          + (this.shift ? '&shift=' + this.shift : ''), '_blank');
      }
    }
  };
})();
