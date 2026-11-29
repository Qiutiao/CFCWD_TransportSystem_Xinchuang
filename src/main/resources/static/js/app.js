/* 主应用：登录 / 布局 / 路由 / 强制改密 / 待签弹窗 */
(function () {

  var App = {
    // 必须用 reactive 包装：state 会被 App.loadMeta 等外部函数直接赋值，普通对象不会被 Vue 追踪
    state: Vue.reactive({
      booted: false,
      user: { role: '', username: '' },
      template: { groups: [], checks: [] },
      stations: [],
      settings: {},
      pending: 0
    }),
    today: function () {
      var d = new Date();
      return d.getFullYear() + '-' + String(d.getMonth() + 1).padStart(2, '0') + '-' + String(d.getDate()).padStart(2, '0');
    },
    daysAgo: function (n) {
      var d = new Date(Date.now() - n * 86400000);
      return d.getFullYear() + '-' + String(d.getMonth() + 1).padStart(2, '0') + '-' + String(d.getDate()).padStart(2, '0');
    },
    currentShift: function () {
      var h = new Date().getHours();
      return (h >= 6 && h < 18) ? 'DAY' : 'NIGHT';
    },
    loadMeta: function () {
      var self = this;
      return Api.get('/api/meta/app').then(function (d) {
        self.state.user = d.user;
        self.state.template = d.template || { groups: [], checks: [] };
        self.state.stations = d.stations || [];
        self.state.settings = d.settings || {};
        self.state.pending = d.pending || 0;
        self.state.booted = true;
      });
    },
    refreshPending: function () {
      var self = this;
      Api.get('/api/meta/pending').then(function (n) { self.state.pending = n; }).catch(function () {});
    },
    needChangePassword: function () {
      if (this.rootVm) { this.rootVm.pwdDlg.visible = true; }
    }
  };
  window.App = App;

  window.RootApp = {
    template: `
    <div ref="root">

      <!-- 登录页 -->
      <div v-if="!state.booted" class="login-wrap">
        <div class="login-card">
          <div class="login-title">赤峰车务段运输管理系统（信创版）</div>
          <el-form @submit.enter.prevent="doLogin">
            <el-form-item>
              <el-input v-model="login.username" placeholder="用户名" size="large" autofocus>
                <template #prefix><el-icon><User></User></el-icon></template>
              </el-input>
            </el-form-item>
            <el-form-item>
              <el-input v-model="login.password" type="password" placeholder="密码" size="large" show-password @keyup.enter="doLogin">
                <template #prefix><el-icon><Lock></Lock></el-icon></template>
              </el-input>
            </el-form-item>
            <el-button type="primary" size="large" style="width:100%" :loading="login.busy" @click="doLogin">登 录</el-button>
          </el-form>
          <div class="login-foot">请使用 Chrome 浏览器访问</div>
        </div>
      </div>

      <!-- 主框架 -->
      <el-container v-else class="layout">
        <el-aside class="aside" width="200px">
          <div class="logo">赤峰车务段<small>运输管理系统</small></div>
          <el-menu :default-active="route" @select="onMenuSelect">
            <template v-if="state.user.role==='STATION'">
              <el-menu-item index="/report-query"><el-icon><DataAnalysis></el-icon>车站运输统计</el-menu-item>
              <el-menu-item index="/command">
                <el-badge :value="state.pending" :hidden="!state.pending" class="menu-badge">
                  <el-icon><Bell></el-icon>&nbsp;命令签收
                </el-badge>
              </el-menu-item>
            </template>
            <template v-if="state.user.role==='DISPATCH'">
              <el-menu-item index="/report-query"><el-icon><DataAnalysis></el-icon>车站运输统计</el-menu-item>
              <el-menu-item index="/summary-entry"><el-icon><Tickets></el-icon>汇总运输统计</el-menu-item>
              <el-menu-item index="/summary-query"><el-icon><Search></el-icon>汇总查询</el-menu-item>
              <el-menu-item index="/command"><el-icon><Promotion></el-icon>命令管理</el-menu-item>
            </template>
            <template v-if="state.user.role==='ADMIN'">
              <el-menu-item index="/report-query"><el-icon><DataAnalysis></el-icon>车站运输统计</el-menu-item>
              <el-menu-item index="/summary-entry"><el-icon><Tickets></el-icon>汇总运输统计</el-menu-item>
              <el-menu-item index="/summary-query"><el-icon><Search></el-icon>汇总查询</el-menu-item>
              <el-menu-item index="/command"><el-icon><Promotion></el-icon>命令管理</el-menu-item>
              <el-menu-item index="/admin/users"><el-icon><UserFilled></el-icon>账号管理</el-menu-item>
              <el-menu-item index="/admin/stations"><el-icon><OfficeBuilding></el-icon>车站管理</el-menu-item>
              <el-menu-item index="/admin/config"><el-icon><Setting></el-icon>模板与设置</el-menu-item>
              <el-menu-item index="/admin/logs"><el-icon><Document></el-icon>审计日志</el-menu-item>
            </template>
          </el-menu>
        </el-aside>
        <el-container>
          <el-header class="header" height="56px">
            <div class="left">{{ pageTitle }}</div>
            <div class="right">
              <el-badge :value="state.pending" :hidden="!state.pending" style="margin-right:18px">
                <el-button circle size="small" @click="openPending"><el-icon><Bell></el-icon></el-button>
              </el-badge>
              <span class="who">{{ whoText }}</span>
              <el-button size="small" @click="logout">退 出</el-button>
            </div>
          </el-header>
          <el-main class="main">
            <component :is="routeComp"></component>
          </el-main>
        </el-container>
      </el-container>

      <!-- 强制改密对话框 -->
      <el-dialog v-model="pwdDlg.visible" title="修改初始密码" width="440px" :close-on-click-modal="false"
                 :show-close="false" :close-on-press-escape="false">
        <el-alert type="warning" :closable="false" title="首次登录（或密码被管理员重置后）必须先修改密码" style="margin-bottom:14px"></el-alert>
        <el-form label-width="90px">
          <el-form-item label="原密码">
            <el-input v-model="pwdDlg.oldPassword" type="password" show-password></el-input>
          </el-form-item>
          <el-form-item label="新密码">
            <el-input v-model="pwdDlg.newPassword" type="password" show-password placeholder="至少6位"></el-input>
          </el-form-item>
          <el-form-item label="确认新密码">
            <el-input v-model="pwdDlg.confirm" type="password" show-password></el-input>
          </el-form-item>
        </el-form>
        <template #footer>
          <el-button type="primary" :loading="pwdDlg.busy" @click="doChangePwd">确认修改</el-button>
        </template>
      </el-dialog>

      <!-- 未签收命令弹窗 -->
      <el-dialog v-model="pendDlg.visible" title="您有未签收的调度命令" width="760px" :close-on-click-modal="false">
        <el-alert type="warning" :closable="false" :title="'共 ' + pendDlg.rows.length + ' 条命令待签收，请下载附件后签收'"
                  style="margin-bottom:12px"></el-alert>
        <el-table :data="pendDlg.rows" border size="small" max-height="380">
          <el-table-column prop="title" label="命令标题" min-width="200"></el-table-column>
          <el-table-column prop="docNo" label="文号" width="130">
            <template #default="s">{{ s.row.docNo || '-' }}</template>
          </el-table-column>
          <el-table-column prop="uploadTime" label="上传时间" width="150"></el-table-column>
          <el-table-column label="操作" width="200" class-name="cell-btns">
            <template #default="s">
              <el-button size="small" @click="downloadFiles(s.row)">下载附件{{ (s.row.files||[]).length>1 ? '（'+s.row.files.length+'）' : '' }}</el-button>
              <el-button type="primary" size="small" @click="signOne(s.row)">签 收</el-button>
            </template>
          </el-table-column>
        </el-table>
        <template #footer>
          <el-button @click="pendDlg.visible=false">稍后处理</el-button>
        </template>
      </el-dialog>

    </div>`,
    data: function () {
      return {
        state: App.state,
        route: '/report-entry',
        login: { username: '', password: '', busy: false },
        pwdDlg: { visible: false, busy: false, oldPassword: '', newPassword: '', confirm: '' },
        pendDlg: { visible: false, rows: [] }
      };
    },
    computed: {
      routeComp: function () {
        var map = {
          '/report-query': window.ReportQuery,
          '/summary-entry': window.SummaryEntry,
          '/summary-query': window.SummaryQuery,
          '/command': window.CommandPage,
          '/admin/users': window.AdminUsers,
          '/admin/stations': window.AdminStations,
          '/admin/config': window.AdminConfig,
          '/admin/logs': window.AdminLogs
        };
        return map[this.route] || window.ReportQuery;
      },
      pageTitle: function () {
        var names = {
          '/report-query': '车站运输统计',
          '/summary-entry': '汇总运输统计',
          '/summary-query': '全段汇总报表查询',
          '/command': this.state.user.role === 'STATION' ? '命令签收' : '命令管理',
          '/admin/users': '账号管理',
          '/admin/stations': '车站管理',
          '/admin/config': '模板与设置',
          '/admin/logs': '审计日志'
        };
        return names[this.route] || '车务段管理系统';
      },
      whoText: function () {
        var u = this.state.user;
        var role = { ADMIN: '段管理员', DISPATCH: '调度', STATION: '车站' }[u.role] || '';
        var parts = [];
        if (u.stationName) { parts.push(u.stationName); }
        if (role && role !== u.realName) { parts.push(role); }
        return (u.realName || u.username) + (parts.length ? '（' + parts.join(' · ') + '）' : '');
      },
      isStation: function () { return this.state.user.role === 'STATION'; }
    },
    mounted: function () {
      var self = this;
      App.rootVm = self;
      window.addEventListener('hashchange', function () { self.syncRoute(); });
      App.loadMeta()
        .then(function () { self.afterBoot(); })
        .catch(function () { /* 未登录，停留在登录页 */ })
        .finally(function () { Api.done(); });
    },
    methods: {
      onMenuSelect: function (index) {
        location.hash = '#' + index;
        this.route = index;
      },
      syncRoute: function () {
        var h = location.hash.replace('#', '') || '/';
        if (h !== '/' && this.isValidRoute(h)) { this.route = h; }
      },
      isValidRoute: function (h) {
        return ['/report-query', '/summary-entry', '/summary-query', '/command', '/admin/users',
          '/admin/stations', '/admin/config', '/admin/logs'].indexOf(h) >= 0;
      },
      afterBoot: function () {
        var self = this;
        this.syncRoute();
        // 默认页：统一进入报表查询（录入入口在查询页内）
        if (location.hash === '' || location.hash === '#/' || !this.isValidRoute(location.hash.replace('#', ''))) {
          location.hash = '#/report-query';
          this.route = '/report-query';
        }
        if (this.state.user.mustChange) {
          this.pwdDlg.visible = true;
        } else if (this.isStation && this.state.pending > 0) {
          this.openPending();
        }
        // 定时刷新待签数（10 分钟）
        setInterval(function () { App.refreshPending(); }, 600000);
      },
      doLogin: function () {
        var self = this;
        if (!this.login.username || !this.login.password) {
          ElementPlus.ElMessage.warning('请输入用户名和密码');
          return;
        }
        this.login.busy = true;
        Api.post('/api/auth/login', { username: this.login.username, password: this.login.password })
          .then(function () { return App.loadMeta(); })
          .then(function () { self.afterBoot(); })
          .catch(function (e) { ElementPlus.ElMessage.error(Api.errMsg(e)); })
          .finally(function () { self.login.busy = false; });
      },
      logout: function () {
        Api.post('/api/auth/logout').catch(function () {}).finally(function () {
          try { sessionStorage.removeItem('depot.summary.alerts'); } catch (e) { /* ignore */ }
          location.reload();
        });
      },
      openChangePwd: function () {
        this.pwdDlg.oldPassword = '';
        this.pwdDlg.newPassword = '';
        this.pwdDlg.confirm = '';
        this.pwdDlg.visible = true;
      },
      doChangePwd: function () {
        var self = this;
        if (!this.pwdDlg.newPassword || this.pwdDlg.newPassword.length < 6) {
          ElementPlus.ElMessage.warning('新密码长度至少 6 位');
          return;
        }
        if (this.pwdDlg.newPassword !== this.pwdDlg.confirm) {
          ElementPlus.ElMessage.warning('两次输入的新密码不一致');
          return;
        }
        this.pwdDlg.busy = true;
        Api.post('/api/auth/change-password', {
          oldPassword: this.pwdDlg.oldPassword, newPassword: this.pwdDlg.newPassword
        })
          .then(function () {
            ElementPlus.ElMessage.success('密码修改成功');
            self.pwdDlg.visible = false;
            if (self.state.user) { self.state.user.mustChange = false; }
            self.resumeAfterPasswordChange();
          })
          .catch(function (e) { ElementPlus.ElMessage.error(Api.errMsg(e)); })
          .finally(function () { self.pwdDlg.busy = false; });
      },
      /** 改密成功后补齐引导数据（首次登录时 meta 可能尚未加载成功），再执行默认跳转与待签弹窗 */
      resumeAfterPasswordChange: function () {
        var self = this;
        var next = function () {
          self.afterBoot();
        };
        if (this.state.booted) {
          next();
        } else {
          App.loadMeta().then(next).catch(function (e) {
            ElementPlus.ElMessage.error(Api.errMsg(e));
          });
        }
      },
      openPending: function () {
        var self = this;
        Api.get('/api/commands?mine=unsigned')
          .then(function (d) {
            self.pendDlg.rows = d;
            self.pendDlg.visible = true;
          })
          .catch(function (e) { ElementPlus.ElMessage.error(Api.errMsg(e)); });
      },
      viewFile: function (row) {
        window.open('/api/commands/' + row.id + '/file', '_blank');
      },
      /** 下载附件（仅下载，不提供在线查看） */
      downloadFiles: function (row) {
        var files = row.files || [];
        if (!files.length) {
          window.open('/api/commands/' + row.id + '/file', '_blank');
          return;
        }
        files.forEach(function (f, i) {
          setTimeout(function () { window.open(f.path, '_blank'); }, i * 400);
        });
        if (files.length > 1) {
          ElementPlus.ElMessage.info('共 ' + files.length + ' 个附件，浏览器若拦截弹窗请允许后重试');
        }
      },
      /** 签收：签收人由用户手工填写 */
      signOne: function (row) {
        var self = this;
        ElementPlus.ElMessageBox.prompt('请填写签收人', '命令签收', {
          confirmButtonText: '确认签收',
          cancelButtonText: '取消',
          inputPlaceholder: '签收人姓名',
          inputValidator: function (v) {
            return (v && v.trim()) ? true : '请填写签收人';
          }
        }).then(function (res) {
          return Api.post('/api/commands/' + row.id + '/sign', { signUser: res.value.trim() });
        }).then(function () {
          ElementPlus.ElMessage.success('已签收【' + row.title + '】');
          self.openPending();
          App.refreshPending();
        }).catch(function (e) {
          if (e !== 'cancel' && e !== 'close') { ElementPlus.ElMessage.error(Api.errMsg(e)); }
        });
      }
    }
  };

  var vueApp = Vue.createApp(window.RootApp);
  vueApp.use(ElementPlus, { locale: ElementPlusLocaleZhCn });
  for (var name in ElementPlusIconsVue) {
    vueApp.component(name, ElementPlusIconsVue[name]);
  }
  vueApp.mount('#app');
})();
