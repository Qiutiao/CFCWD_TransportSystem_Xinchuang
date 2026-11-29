/* 命令签收：列表/签收（车站）、上传/督办（调度与管理员） */
(function () {

  window.CommandPage = {
    template: `
    <div class="page-card">
      <div class="tool-bar">
        <el-date-picker v-model="from" type="date" value-format="YYYY-MM-DD" style="width:140px" placeholder="上传开始日期"></el-date-picker>
        <span class="muted">至</span>
        <el-date-picker v-model="to" type="date" value-format="YYYY-MM-DD" style="width:140px" placeholder="上传结束日期"></el-date-picker>
        <el-input v-model="keyword" style="width:180px" placeholder="标题/文号" clearable @keyup.enter="query"></el-input>
        <el-button type="primary" @click="query">查 询</el-button>
        <div class="spacer"></div>
        <el-button v-if="canUpload" type="primary" @click="openUpload">上传命令</el-button>
      </div>

      <!-- 车站视图 -->
      <el-table v-if="isStation" :data="rows" border stripe size="small" v-loading="loading">
        <el-table-column prop="title" label="命令标题" min-width="220"></el-table-column>
        <el-table-column prop="docNo" label="文号" width="140">
          <template #default="s">{{ s.row.docNo || '-' }}</template>
        </el-table-column>
        <el-table-column prop="sourceUnit" label="来源单位" width="130">
          <template #default="s">{{ s.row.sourceUnit || '-' }}</template>
        </el-table-column>
        <el-table-column prop="cmdDate" label="命令日期" width="100">
          <template #default="s">{{ s.row.cmdDate || '-' }}</template>
        </el-table-column>
        <el-table-column label="附件" width="110">
          <template #default="s">
            <el-button link type="primary" @click="viewFiles(s.row)">{{ (s.row.files || []).length }} 个附件</el-button>
          </template>
        </el-table-column>
        <el-table-column prop="uploadTime" label="上传时间" width="150"></el-table-column>
        <el-table-column label="签收状态" width="100">
          <template #default="s">
            <span v-if="s.row.mySigned" class="success">已签收</span>
            <span v-else class="danger"><b>未签收</b></span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="150" class-name="cell-btns">
          <template #default="s">
            <el-button v-if="!s.row.mySigned" type="primary" size="small" @click="openSign(s.row)">签 收</el-button>
            <el-button size="small" @click="viewFiles(s.row)">查看附件</el-button>
          </template>
        </el-table-column>
      </el-table>

      <!-- 调度/管理员视图 -->
      <el-table v-else :data="rows" border stripe size="small" v-loading="loading">
        <el-table-column prop="title" label="命令标题" min-width="220"></el-table-column>
        <el-table-column prop="docNo" label="文号" width="130">
          <template #default="s">{{ s.row.docNo || '-' }}</template>
        </el-table-column>
        <el-table-column prop="sourceUnit" label="来源单位" width="120">
          <template #default="s">{{ s.row.sourceUnit || '-' }}</template>
        </el-table-column>
        <el-table-column prop="cmdDate" label="命令日期" width="100">
          <template #default="s">{{ s.row.cmdDate || '-' }}</template>
        </el-table-column>
        <el-table-column label="附件" width="100">
          <template #default="s">
            <el-button link type="primary" @click="viewFiles(s.row)">{{ (s.row.files || []).length }} 个</el-button>
          </template>
        </el-table-column>
        <el-table-column prop="uploadBy" label="上传人" width="90"></el-table-column>
        <el-table-column prop="uploadTime" label="上传时间" width="150"></el-table-column>
        <el-table-column label="签收进度" width="110" align="center">
          <template #default="s">
            <el-tag v-if="s.row.signedCount >= s.row.targetCount" type="success" size="small">全部签收</el-tag>
            <el-tag v-else type="warning" size="small">{{ s.row.signedCount }}/{{ s.row.targetCount }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="190" class-name="cell-btns">
          <template #default="s">
            <el-button type="primary" size="small" @click="openReceipts(s.row)">签收清单</el-button>
            <el-button size="small" @click="viewFiles(s.row)">附件</el-button>
          </template>
        </el-table-column>
      </el-table>

      <!-- 附件列表对话框 -->
      <el-dialog v-model="fileDlg.visible" :title="'附件 - ' + (fileDlg.row.title || '')" width="560px">
        <el-table :data="fileDlg.files" border size="small" max-height="360">
          <el-table-column type="index" label="#" width="50"></el-table-column>
          <el-table-column prop="fileName" label="文件名" min-width="240"></el-table-column>
          <el-table-column label="大小" width="90" align="right">
            <template #default="s">{{ sizeText(s.row.fileSize) }}</template>
          </el-table-column>
          <el-table-column label="操作" width="110" class-name="cell-btns">
            <template #default="s">
              <el-button size="small" plain @click="openFile(s.row, false)">下 载</el-button>
            </template>
          </el-table-column>
        </el-table>
        <template #footer><el-button type="primary" @click="fileDlg.visible=false">关 闭</el-button></template>
      </el-dialog>

      <!-- 签收对话框（车站） -->
      <el-dialog v-model="signDlg.visible" title="命令签收" width="480px" :close-on-click-modal="false">
        <div style="margin-bottom:8px"><b>{{ signDlg.row.title }}</b></div>
        <div class="muted" style="margin-bottom:4px">文号：{{ signDlg.row.docNo || '-' }}；来源：{{ signDlg.row.sourceUnit || '-' }}</div>
        <div style="margin-bottom:14px">
          <el-button plain size="small" @click="viewFiles(signDlg.row)">下载附件（{{ (signDlg.row.files || []).length }} 个）</el-button>
        </div>
        <el-input v-model="signDlg.signUser" maxlength="32" placeholder="请填写签收人（必填）"></el-input>
        <template #footer>
          <el-button @click="signDlg.visible=false">取 消</el-button>
          <el-button type="primary" :loading="signDlg.busy" @click="doSign">确认签收</el-button>
        </template>
      </el-dialog>

      <!-- 签收清单（调度/管理员） -->
      <el-dialog v-model="rcDlg.visible" :title="'签收清单 - ' + (rcDlg.row.title || '')" width="640px">
        <el-table :data="rcDlg.rows" border size="small" max-height="420">
          <el-table-column type="index" label="#" width="50"></el-table-column>
          <el-table-column prop="stationName" label="车站" width="120"></el-table-column>
          <el-table-column label="状态" width="90">
            <template #default="s">
              <span v-if="s.row.signed" class="success">已签收</span>
              <span v-else class="danger">未签收</span>
            </template>
          </el-table-column>
          <el-table-column prop="signUser" label="签收人" width="100">
            <template #default="s">{{ s.row.signUser || '-' }}</template>
          </el-table-column>
          <el-table-column prop="signTime" label="签收时间" width="160">
            <template #default="s">{{ s.row.signTime || '-' }}</template>
          </el-table-column>
          <el-table-column prop="remark" label="备注">
            <template #default="s">{{ s.row.remark || '-' }}</template>
          </el-table-column>
        </el-table>
        <template #footer>
          <el-button @click="exportReceipts">导出 Excel</el-button>
          <el-button type="primary" @click="rcDlg.visible=false">关 闭</el-button>
        </template>
      </el-dialog>

      <!-- 上传命令（调度/管理员） -->
      <el-dialog v-model="upDlg.visible" title="上传命令并下发" width="680px" :close-on-click-modal="false">
        <el-form label-width="90px">
          <el-form-item label="命令标题" required>
            <el-input v-model="upDlg.title" maxlength="200" placeholder="如：关于加强冬季行车安全的调度命令"></el-input>
          </el-form-item>
          <el-form-item label="文号">
            <el-input v-model="upDlg.docNo" maxlength="100" placeholder="如：调度令〔2026〕118号" style="width:300px"></el-input>
          </el-form-item>
          <el-form-item label="来源单位">
            <el-input v-model="upDlg.sourceUnit" maxlength="100" placeholder="如：集团公司调度所" style="width:300px"></el-input>
          </el-form-item>
          <el-form-item label="命令日期">
            <el-date-picker v-model="upDlg.cmdDate" type="date" value-format="YYYY-MM-DD" style="width:200px"></el-date-picker>
          </el-form-item>
          <el-form-item label="下发车站" required>
            <div style="width:100%">
              <el-checkbox :indeterminate="upDlg.indeterminate" v-model="upDlg.checkAll" @change="onCheckAll">全选（{{ stations.length }} 站）</el-checkbox>
              <el-checkbox-group v-model="upDlg.stationIds" style="max-height:150px;overflow-y:auto;border:1px solid #eee;padding:8px;border-radius:4px">
                <el-checkbox v-for="s in stations" :key="s.id" :label="s.id" style="margin-right:14px">{{ s.name }}</el-checkbox>
              </el-checkbox-group>
            </div>
          </el-form-item>
          <el-form-item label="附件" required>
            <input type="file" ref="fileInput" multiple>
            <div class="muted" style="font-size:12px;margin-top:4px">
              可一次选择多个文件（最多 20 个，单文件 ≤100MB），支持任意格式：doc/docx/xls/xlsx/pdf/ofd/odf/zip/rar/7z/图片等
            </div>
          </el-form-item>
          <el-form-item label="备注">
            <el-input v-model="upDlg.remark" type="textarea" :rows="2" maxlength="500"></el-input>
          </el-form-item>
        </el-form>
        <template #footer>
          <el-button @click="upDlg.visible=false">取 消</el-button>
          <el-button type="primary" :loading="upDlg.busy" @click="doUpload">上传并下发</el-button>
        </template>
      </el-dialog>
    </div>`,
    data: function () {
      return {
        from: '', to: '', keyword: '',
        rows: [], loading: false,
        signDlg: { visible: false, row: {}, signUser: '', busy: false },
        fileDlg: { visible: false, row: {}, files: [] },
        rcDlg: { visible: false, row: {}, rows: [] },
        upDlg: {
          visible: false, busy: false, title: '', docNo: '', sourceUnit: '', cmdDate: App.today(),
          remark: '', stationIds: [], checkAll: false, indeterminate: false
        }
      };
    },
    computed: {
      isStation: function () { return App.state.user.role === 'STATION'; },
      canUpload: function () {
        var r = App.state.user.role;
        return r === 'DISPATCH' || r === 'ADMIN';
      },
      stations: function () { return (App.state.stations || []).filter(function (s) { return s.enabled === 1; }); }
    },
    mounted: function () { this.query(); },
    methods: {
      query: function () {
        var self = this;
        this.loading = true;
        var q = '?from=' + (this.from || '') + '&to=' + (this.to || '')
          + (this.keyword ? '&keyword=' + encodeURIComponent(this.keyword) : '');
        Api.get('/api/commands' + q)
          .then(function (d) { self.rows = d; })
          .catch(function (e) { ElementPlus.ElMessage.error(Api.errMsg(e)); })
          .finally(function () { self.loading = false; });
      },
      fileLabel: function (row) {
        if (!row.fileName) return '-';
        var n = row.fileName;
        return n.length > 12 ? n.substring(0, 12) + '…' : n;
      },
      sizeText: function (n) {
        if (!n && n !== 0) return '-';
        if (n < 1024) return n + ' B';
        if (n < 1024 * 1024) return (n / 1024).toFixed(1) + ' KB';
        return (n / 1024 / 1024).toFixed(2) + ' MB';
      },
      viewFiles: function (row) {
        var self = this;
        this.fileDlg.row = row;
        this.fileDlg.files = row.files || [];
        this.fileDlg.visible = true;
        // 列表接口已带 files；若为空再取详情（兼容旧数据）
        if (!this.fileDlg.files.length) {
          Api.get('/api/commands/' + row.id).then(function (d) {
            self.fileDlg.files = d.files || [];
          }).catch(function (e) { ElementPlus.ElMessage.error(Api.errMsg(e)); });
        }
      },
      openFile: function (file, inline) {
        var url = file.path + (inline ? '?inline=true' : '');
        window.open(url, '_blank');
      },
      viewFile: function (row, download) {
        // 兼容旧入口：打开第一个附件
        window.open('/api/commands/' + row.id + '/file' + (download ? '' : '?inline=true'), '_blank');
      },
      openSign: function (row) {
        this.signDlg.row = row;
        this.signDlg.signUser = '';
        this.signDlg.visible = true;
      },
      doSign: function () {
        var self = this;
        if (!this.signDlg.signUser || !this.signDlg.signUser.trim()) {
          ElementPlus.ElMessage.warning('请填写签收人');
          return;
        }
        this.signDlg.busy = true;
        Api.post('/api/commands/' + this.signDlg.row.id + '/sign', { signUser: this.signDlg.signUser.trim() })
          .then(function () {
            ElementPlus.ElMessage.success('签收成功');
            self.signDlg.visible = false;
            self.query();
            App.refreshPending();
          })
          .catch(function (e) { ElementPlus.ElMessage.error(Api.errMsg(e)); })
          .finally(function () { self.signDlg.busy = false; });
      },
      openReceipts: function (row) {
        var self = this;
        this.rcDlg.row = row;
        this.rcDlg.visible = true;
        Api.get('/api/commands/' + row.id + '/receipts')
          .then(function (d) { self.rcDlg.rows = d; })
          .catch(function (e) { ElementPlus.ElMessage.error(Api.errMsg(e)); });
      },
      exportReceipts: function () {
        window.open('/api/commands/' + this.rcDlg.row.id + '/receipts/export', '_blank');
      },
      openUpload: function () {
        this.upDlg.title = ''; this.upDlg.docNo = ''; this.upDlg.sourceUnit = '';
        this.upDlg.cmdDate = App.today(); this.upDlg.remark = '';
        this.upDlg.stationIds = []; this.upDlg.checkAll = false; this.upDlg.indeterminate = false;
        if (this.$refs.fileInput) { this.$refs.fileInput.value = ''; }
        this.upDlg.visible = true;
      },
      onCheckAll: function (v) {
        this.upDlg.stationIds = v ? this.stations.map(function (s) { return s.id; }) : [];
        this.upDlg.indeterminate = false;
      },
      doUpload: function () {
        var self = this;
        var fileEl = this.$refs.fileInput;
        if (!this.upDlg.title) { ElementPlus.ElMessage.warning('请填写命令标题'); return; }
        if (!this.upDlg.stationIds.length) { ElementPlus.ElMessage.warning('请选择下发车站'); return; }
        if (!fileEl || !fileEl.files || !fileEl.files.length) { ElementPlus.ElMessage.warning('请选择附件'); return; }
        if (fileEl.files.length > 20) { ElementPlus.ElMessage.warning('单条命令最多 20 个附件'); return; }
        var fd = new FormData();
        fd.append('title', this.upDlg.title);
        fd.append('docNo', this.upDlg.docNo || '');
        fd.append('sourceUnit', this.upDlg.sourceUnit || '');
        fd.append('cmdDate', this.upDlg.cmdDate || '');
        fd.append('remark', this.upDlg.remark || '');
        fd.append('stationIds', this.upDlg.stationIds.join(','));
        for (var i = 0; i < fileEl.files.length; i++) {
          fd.append('files', fileEl.files[i]);
        }
        this.upDlg.busy = true;
        Api.upload('/api/commands', fd)
          .then(function (r) {
            ElementPlus.ElMessage.success('上传成功：' + fileEl.files.length + ' 个附件，已下发 ' + r.targetCount + ' 个车站');
            self.upDlg.visible = false;
            self.query();
          })
          .catch(function (e) { ElementPlus.ElMessage.error(Api.errMsg(e)); })
          .finally(function () { self.upDlg.busy = false; });
      }
    }
  };
})();
