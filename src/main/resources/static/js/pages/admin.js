/* 管理页：账号 / 车站 / 模板与设置 / 审计日志（仅段管理员） */
(function () {

  /* ---------- 账号管理 ---------- */
  window.AdminUsers = {
    template: `
    <div class="page-card">
      <div class="tool-bar">
        <span style="font-weight:bold;color:#1c3d5a">账号管理</span>
        <div class="spacer"></div>
        <el-button type="primary" @click="openCreate">新增账号</el-button>
      </div>
      <el-table :data="rows" border stripe size="small" v-loading="loading" max-height="580">
        <el-table-column prop="username" label="用户名" width="130"></el-table-column>
        <el-table-column prop="realName" label="姓名" width="140">
          <template #default="s">{{ s.row.realName || '-' }}</template>
        </el-table-column>
        <el-table-column label="角色" width="110">
          <template #default="s">{{ roleLabel(s.row.role) }}</template>
        </el-table-column>
        <el-table-column prop="stationName" label="所属车站" width="130">
          <template #default="s">{{ s.row.stationName || '-' }}</template>
        </el-table-column>
        <el-table-column label="状态" width="90">
          <template #default="s">
            <el-tag v-if="s.row.enabled" type="success" size="small">启用</el-tag>
            <el-tag v-else type="info" size="small">停用</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="待改密" width="90">
          <template #default="s">
            <el-tag v-if="s.row.mustChange" type="warning" size="small">未改初始密码</el-tag>
            <span v-else class="muted">-</span>
          </template>
        </el-table-column>
        <el-table-column prop="createTime" label="创建时间" width="160"></el-table-column>
        <el-table-column label="操作" width="310" class-name="cell-btns">
          <template #default="s">
            <el-button size="small" @click="openEdit(s.row)">编辑</el-button>
            <el-button size="small" type="warning" plain @click="openReset(s.row)">重置密码</el-button>
            <el-button v-if="s.row.role!=='ADMIN'" size="small" type="danger" plain @click="del(s.row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>

      <el-dialog v-model="dlg.visible" :title="dlg.isEdit ? '编辑账号' : '新增账号'" width="460px" :close-on-click-modal="false">
        <el-form label-width="90px">
          <el-form-item label="用户名">
            <el-input v-model="dlg.username" :disabled="dlg.isEdit" maxlength="32"></el-input>
          </el-form-item>
          <el-form-item label="姓名">
            <el-input v-model="dlg.realName" maxlength="64"></el-input>
          </el-form-item>
          <el-form-item label="角色">
            <el-select v-model="dlg.role" style="width:100%">
              <!-- 段管理员为内置唯一账号：新增不提供该角色，编辑时仅回显已有管理员 -->
              <el-option v-if="dlg.isEdit && dlg.role==='ADMIN'" label="段管理员" value="ADMIN"></el-option>
              <el-option label="调度" value="DISPATCH"></el-option>
              <el-option label="车站" value="STATION"></el-option>
            </el-select>
          </el-form-item>
          <el-form-item label="所属车站" v-if="dlg.role==='STATION'">
            <el-select v-model="dlg.stationId" style="width:100%" filterable>
              <el-option v-for="s in stations" :key="s.id" :label="s.name" :value="s.id"></el-option>
            </el-select>
          </el-form-item>
          <el-form-item label="启用" v-if="dlg.isEdit">
            <el-switch v-model="dlg.enabled"></el-switch>
          </el-form-item>
          <el-form-item label="初始密码" v-if="!dlg.isEdit">
            <el-input v-model="dlg.password" show-password maxlength="32" placeholder="至少6位，首次登录将强制修改"></el-input>
          </el-form-item>
        </el-form>
        <template #footer>
          <el-button @click="dlg.visible=false">取 消</el-button>
          <el-button type="primary" :loading="dlg.busy" @click="save">保 存</el-button>
        </template>
      </el-dialog>

      <el-dialog v-model="resetDlg.visible" :title="'重置密码 - ' + resetDlg.username" width="420px" :close-on-click-modal="false">
        <el-input v-model="resetDlg.newPassword" show-password maxlength="32" placeholder="新密码（至少6位）"></el-input>
        <template #footer>
          <el-button @click="resetDlg.visible=false">取 消</el-button>
          <el-button type="primary" :loading="resetDlg.busy" @click="doReset">确认重置</el-button>
        </template>
      </el-dialog>
    </div>`,
    data: function () {
      return {
        rows: [], loading: false,
        dlg: { visible: false, isEdit: false, busy: false, id: null, username: '', realName: '', role: 'STATION', stationId: null, enabled: true, password: '' },
        resetDlg: { visible: false, busy: false, id: null, username: '', newPassword: '' }
      };
    },
    computed: {
      stations: function () { return App.state.stations || []; }
    },
    mounted: function () { this.query(); },
    methods: {
      roleLabel: function (r) { return { ADMIN: '段管理员', DISPATCH: '调度', STATION: '车站' }[r] || r; },
      query: function () {
        var self = this;
        this.loading = true;
        Api.get('/api/admin/users')
          .then(function (d) { self.rows = d; })
          .catch(function (e) { ElementPlus.ElMessage.error(Api.errMsg(e)); })
          .finally(function () { self.loading = false; });
      },
      openCreate: function () {
        Object.assign(this.dlg, { visible: true, isEdit: false, username: '', realName: '', role: 'STATION', stationId: null, enabled: true, password: '' });
      },
      openEdit: function (row) {
        Object.assign(this.dlg, {
          visible: true, isEdit: true, id: row.id, username: row.username, realName: row.realName,
          role: row.role, stationId: row.stationId, enabled: row.enabled, password: ''
        });
      },
      save: function () {
        var self = this;
        this.dlg.busy = true;
        var p;
        if (this.dlg.isEdit) {
          p = Api.put('/api/admin/users/' + this.dlg.id, {
            realName: this.dlg.realName, role: this.dlg.role, stationId: this.dlg.stationId, enabled: this.dlg.enabled
          });
        } else {
          p = Api.post('/api/admin/users', {
            username: this.dlg.username, password: this.dlg.password, realName: this.dlg.realName,
            role: this.dlg.role, stationId: this.dlg.stationId
          });
        }
        p.then(function () {
            ElementPlus.ElMessage.success('保存成功');
            self.dlg.visible = false;
            self.query();
          })
          .catch(function (e) { ElementPlus.ElMessage.error(Api.errMsg(e)); })
          .finally(function () { self.dlg.busy = false; });
      },
      openReset: function (row) {
        Object.assign(this.resetDlg, { visible: true, id: row.id, username: row.username, newPassword: '' });
      },
      del: function (row) {
        var self = this;
        ElementPlus.ElMessageBox.confirm('本操作不可逆，是否删除？', '删除账号【' + row.username + '】', {
          type: 'warning',
          confirmButtonText: '确认删除',
          cancelButtonText: '取消',
          confirmButtonClass: 'el-button--danger'
        })
          .then(function () { return Api.del('/api/admin/users/' + row.id); })
          .then(function () {
            ElementPlus.ElMessage.success('已删除');
            self.query();
          })
          .catch(function (e) { if (e !== 'cancel') ElementPlus.ElMessage.error(Api.errMsg(e)); });
      },
      doReset: function () {
        var self = this;
        this.resetDlg.busy = true;
        Api.put('/api/admin/users/' + this.resetDlg.id + '/reset-password', { newPassword: this.resetDlg.newPassword })
          .then(function () {
            ElementPlus.ElMessage.success('密码已重置，该账号下次登录将强制修改');
            self.resetDlg.visible = false;
            self.query();
          })
          .catch(function (e) { ElementPlus.ElMessage.error(Api.errMsg(e)); })
          .finally(function () { self.resetDlg.busy = false; });
      }
    }
  };

  /* ---------- 车站管理 ---------- */
  window.AdminStations = {
    template: `
    <div class="page-card">
      <div class="tool-bar">
        <span style="font-weight:bold;color:#1c3d5a">车站管理</span>
        <div class="spacer"></div>
        <el-button type="primary" @click="openCreate">新增车站</el-button>
      </div>
      <el-table :data="rows" border stripe size="small" v-loading="loading" max-height="580">
        <el-table-column prop="code" label="代码" width="110"></el-table-column>
        <el-table-column prop="name" label="车站名称" width="180"></el-table-column>
        <el-table-column prop="sortNo" label="排序" width="80" align="center"></el-table-column>
        <el-table-column label="状态" width="90">
          <template #default="s">
            <el-tag v-if="s.row.enabled" type="success" size="small">启用</el-tag>
            <el-tag v-else type="info" size="small">停用</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="userCount" label="账号数" width="90" align="center"></el-table-column>
        <el-table-column label="操作" width="200" class-name="cell-btns">
          <template #default="s">
            <el-button size="small" @click="openEdit(s.row)">编辑</el-button>
            <el-button size="small" type="danger" plain @click="del(s.row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>

      <el-dialog v-model="dlg.visible" :title="dlg.isEdit ? '编辑车站' : '新增车站'" width="420px" :close-on-click-modal="false">
        <el-form label-width="90px">
          <el-form-item label="代码">
            <el-input v-model="dlg.code" :disabled="dlg.isEdit" maxlength="16" placeholder="字母或数字，如 SZ01"></el-input>
          </el-form-item>
          <el-form-item label="车站名称">
            <el-input v-model="dlg.name" maxlength="64"></el-input>
          </el-form-item>
          <el-form-item label="排序号">
            <el-input-number v-model="dlg.sortNo" :min="1" :max="999" :controls="false" style="width:120px"></el-input-number>
          </el-form-item>
          <el-form-item label="启用" v-if="dlg.isEdit">
            <el-switch v-model="dlg.enabled"></el-switch>
          </el-form-item>
        </el-form>
        <template #footer>
          <el-button @click="dlg.visible=false">取 消</el-button>
          <el-button type="primary" :loading="dlg.busy" @click="save">保 存</el-button>
        </template>
      </el-dialog>
    </div>`,
    data: function () {
      return {
        rows: [], loading: false,
        dlg: { visible: false, isEdit: false, busy: false, id: null, code: '', name: '', sortNo: 999, enabled: true }
      };
    },
    mounted: function () { this.query(); },
    methods: {
      query: function () {
        var self = this;
        this.loading = true;
        Api.get('/api/admin/stations')
          .then(function (d) { self.rows = d; })
          .catch(function (e) { ElementPlus.ElMessage.error(Api.errMsg(e)); })
          .finally(function () { self.loading = false; });
      },
      openCreate: function () {
        Object.assign(this.dlg, { visible: true, isEdit: false, code: '', name: '', sortNo: 999, enabled: true });
      },
      openEdit: function (row) {
        Object.assign(this.dlg, { visible: true, isEdit: true, id: row.id, code: row.code, name: row.name, sortNo: row.sortNo, enabled: row.enabled });
      },
      save: function () {
        var self = this;
        this.dlg.busy = true;
        var p = this.dlg.isEdit
          ? Api.put('/api/admin/stations/' + this.dlg.id, { name: this.dlg.name, sortNo: this.dlg.sortNo, enabled: this.dlg.enabled })
          : Api.post('/api/admin/stations', { code: this.dlg.code, name: this.dlg.name, sortNo: this.dlg.sortNo });
        p.then(function () {
            ElementPlus.ElMessage.success('保存成功');
            self.dlg.visible = false;
            self.query();
            App.loadMeta();
          })
          .catch(function (e) { ElementPlus.ElMessage.error(Api.errMsg(e)); })
          .finally(function () { self.dlg.busy = false; });
      },
      del: function (row) {
        var self = this;
        ElementPlus.ElMessageBox.confirm('本操作不可逆，是否删除？', '删除车站【' + row.name + '】', {
          type: 'warning',
          confirmButtonText: '确认删除',
          cancelButtonText: '取消',
          confirmButtonClass: 'el-button--danger'
        })
          .then(function () { return Api.del('/api/admin/stations/' + row.id); })
          .then(function () {
            ElementPlus.ElMessage.success('已删除');
            self.query();
            App.loadMeta();
          })
          .catch(function (e) { if (e !== 'cancel') ElementPlus.ElMessage.error(Api.errMsg(e)); });
      }
    }
  };

  /* ---------- 模板与设置 ---------- */
  window.AdminConfig = {
    template: `
    <div class="page-card">
      <span style="font-weight:bold;color:#1c3d5a">系统设置</span>
      <el-form label-width="180px" style="max-width:620px;margin-top:14px">
        <el-form-item label="归档数据车站可查（本站）">
          <el-switch v-model="settings.archiveVisibleToStation" @change="saveSettings"></el-switch>
          <span class="muted" style="margin-left:10px">关闭后车站账号看不到"归档数据"页签</span>
        </el-form-item>
        <el-form-item label="可填报/修改日期范围">
          <span class="muted">所有角色统一：今天及前后各 1 天（T-1 ~ T+1），超出由后端拒绝</span>
        </el-form-item>
        <el-form-item label="手动执行归档">
          <el-button type="warning" plain :loading="archiving" @click="archiveRun">立即归档</el-button>
          <span class="muted" style="margin-left:10px">将 1 年前的报表移入归档表（每日 02:30 也会自动执行）</span>
        </el-form-item>
      </el-form>

      <el-divider></el-divider>

      <div class="tool-bar">
        <span style="font-weight:bold;color:#1c3d5a">报表字段模板</span>
        <span class="muted">（JSON 配置驱动录入表单/查询列/Excel 导出；修改后立即生效，历史数据不受影响）</span>
        <div class="spacer"></div>
        <el-button @click="validateTpl">校验格式</el-button>
        <el-button type="primary" :loading="tplSaving" @click="saveTpl">保存模板</el-button>
      </div>
      <el-input v-model="tplText" type="textarea" :rows="22" spellcheck="false"
                style="font-family:Consolas,monospace;font-size:12px"></el-input>
      <div class="muted" style="margin-top:8px">
        模板 v2 结构：<code>shifts.DAY / shifts.NIGHT</code> 各含 <code>sections</code>；section 类型：<br>
        <code>matrix</code>——运输表（rows 行 × columns 组，字段 key 支持 {n} 占位符，按行展开）；<br>
        <code>balance</code>——结存表（rows 行的 keys 映射到列）；<code>fields</code>——普通字段组；<code>text</code>——多行文本。<br>
        字段 type：number / text；sum:true 参与导出合计；修改后立即生效，历史数据不受影响。
      </div>
    </div>`,
    data: function () {
      return {
        settings: {
          archiveVisibleToStation: true,
          lockAfterShift: true,
          lockGraceHours: 2
        },
        tplText: '',
        tplSaving: false,
        archiving: false
      };
    },
    mounted: function () {
      var self = this;
      Api.get('/api/admin/config')
        .then(function (d) {
          self.settings = d.settings;
          self.tplText = JSON.stringify(d.template, null, 2);
        })
        .catch(function (e) { ElementPlus.ElMessage.error(Api.errMsg(e)); });
    },
    methods: {
      saveSettings: function () {
        Api.put('/api/admin/config/settings', this.settings)
          .then(function () {
            ElementPlus.ElMessage.success('设置已保存');
            App.loadMeta();
          })
          .catch(function (e) { ElementPlus.ElMessage.error(Api.errMsg(e)); });
      },
      archiveRun: function () {
        var self = this;
        this.archiving = true;
        Api.post('/api/admin/archive-run')
          .then(function (n) { ElementPlus.ElMessage.success('归档完成，本次迁移 ' + n + ' 条'); })
          .catch(function (e) { ElementPlus.ElMessage.error(Api.errMsg(e)); })
          .finally(function () { self.archiving = false; });
      },
      validateTpl: function () {
        try {
          var t = JSON.parse(this.tplText);
          if (t.shifts) {
            var keys = Object.keys(t.shifts);
            if (!keys.length) { throw new Error('shifts 不能为空'); }
            keys.forEach(function (k) {
              var s = t.shifts[k];
              if (!s.sections || !s.sections.length) { throw new Error(k + ' 缺少 sections'); }
              s.sections.forEach(function (sec) {
                if (sec.type === 'matrix' && (!sec.tables && !sec.columns)) {
                  throw new Error(k + ' 运输表缺少 tables');
                }
                if (sec.type === 'balance' && (!sec.rows || (!sec.groups && !sec.columns))) {
                  throw new Error(k + ' 结存表缺少 rows/groups');
                }
                if (sec.type === 'fields' && !sec.fields && !sec.groups) { throw new Error(k + ' 字段组缺少 fields'); }
                if (sec.type === 'text' && !sec.key) { throw new Error(k + ' 文本项缺少 key'); }
              });
            });
            ElementPlus.ElMessage.success('格式正确：' + keys.length + ' 个班次（' + keys.join('/') + '）');
            return true;
          }
          if (t.groups && t.groups.length) {
            t.groups.forEach(function (g) {
              if (!g.key || !g.label || !g.fields || !g.fields.length) {
                throw new Error('分组缺少 key/label/fields：' + (g.label || g.key || '?'));
              }
            });
            ElementPlus.ElMessage.success('格式正确（旧版 groups 结构）：' + t.groups.length + ' 个分组');
            return true;
          }
          throw new Error('模板既没有 shifts（新版）也没有 groups（旧版）');
        } catch (e) {
          ElementPlus.ElMessage.error('模板格式错误：' + e.message);
          return false;
        }
      },
      saveTpl: function () {
        var self = this;
        if (!this.validateTpl()) { return; }
        this.tplSaving = true;
        Api.put('/api/admin/config/template', { template: JSON.parse(this.tplText) })
          .then(function () {
            ElementPlus.ElMessage.success('模板已保存');
            App.loadMeta();
          })
          .catch(function (e) { ElementPlus.ElMessage.error(Api.errMsg(e)); })
          .finally(function () { self.tplSaving = false; });
      }
    }
  };

  /* ---------- 审计日志 ---------- */
  window.AdminLogs = {
    template: `
    <div class="page-card">
      <div class="tool-bar">
        <el-input v-model="q.username" style="width:140px" placeholder="用户名" clearable></el-input>
        <el-select v-model="q.action" style="width:160px" placeholder="操作类型" clearable>
          <el-option v-for="a in actions" :key="a.v" :label="a.l" :value="a.v"></el-option>
        </el-select>
        <el-date-picker v-model="q.from" type="date" value-format="YYYY-MM-DD" style="width:140px" placeholder="开始日期"></el-date-picker>
        <span class="muted">至</span>
        <el-date-picker v-model="q.to" type="date" value-format="YYYY-MM-DD" style="width:140px" placeholder="结束日期"></el-date-picker>
        <el-button type="primary" @click="query">查 询</el-button>
      </div>
      <el-table :data="rows" border stripe size="small" v-loading="loading" max-height="540">
        <el-table-column prop="opTime" label="时间" width="160"></el-table-column>
        <el-table-column prop="username" label="用户" width="110"></el-table-column>
        <el-table-column label="操作" width="120">
          <template #default="s">{{ actionLabel(s.row.action) }}</template>
        </el-table-column>
        <el-table-column prop="detail" label="详情" min-width="300"></el-table-column>
        <el-table-column prop="ip" label="IP" width="140">
          <template #default="s">{{ s.row.ip || '-' }}</template>
        </el-table-column>
      </el-table>
      <div class="pager">
        <el-pagination background layout="total, prev, pager, next, sizes" :total="total"
                       v-model:current-page="q.page" v-model:page-size="q.size"
                       :page-sizes="[20, 50, 100]" @current-change="query" @size-change="query"></el-pagination>
      </div>
    </div>`,
    data: function () {
      return {
        q: { username: '', action: '', from: '', to: '', page: 1, size: 20 },
        rows: [], total: 0, loading: false,
        actions: [
          { v: 'LOGIN', l: '登录' }, { v: 'LOGOUT', l: '退出' }, { v: 'PWD_CHANGE', l: '改密' },
          { v: 'REPORT_SAVE', l: '报表保存' }, { v: 'REPORT_DELETE', l: '报表删除' }, { v: 'EXPORT', l: '导出' },
          { v: 'CMD_UPLOAD', l: '命令上传' }, { v: 'CMD_SIGN', l: '命令签收' },
          { v: 'USER_ADMIN', l: '账号管理' }, { v: 'STATION_ADMIN', l: '车站管理' },
          { v: 'CONFIG_CHANGE', l: '配置修改' }, { v: 'ARCHIVE_RUN', l: '执行归档' },
          { v: 'SUMMARY_SAVE', l: '汇总保存' }, { v: 'SUMMARY_AUTO_SAVE', l: '汇总自动保存' },
          { v: 'SUMMARY_EXPORT', l: '汇总导出' }
        ]
      };
    },
    mounted: function () { this.query(); },
    methods: {
      actionLabel: function (a) {
        var f = this.actions.filter(function (x) { return x.v === a; });
        return f.length ? f[0].l : a;
      },
      query: function () {
        var self = this;
        this.loading = true;
        var qs = '?page=' + this.q.page + '&size=' + this.q.size
          + (this.q.username ? '&username=' + encodeURIComponent(this.q.username) : '')
          + (this.q.action ? '&action=' + this.q.action : '')
          + (this.q.from ? '&from=' + this.q.from : '')
          + (this.q.to ? '&to=' + this.q.to : '');
        Api.get('/api/admin/logs' + qs)
          .then(function (d) { self.rows = d.rows; self.total = d.total; })
          .catch(function (e) { ElementPlus.ElMessage.error(Api.errMsg(e)); })
          .finally(function () { self.loading = false; });
      }
    }
  };
})();
