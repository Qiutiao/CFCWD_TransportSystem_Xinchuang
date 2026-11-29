/* 接口封装：统一 JSON/错误处理/CSRF 头 */
window.Api = (function () {
  var booting = true;
  function handle(r) {
    if (r.status === 401) {
      // 首屏引导阶段（尚未登录）不做跳转，交由调用方展示登录页，避免刷新死循环
      if (!booting && window.App && window.App.state.booted) {
        window.App.state.booted = false;
        window.App.state.user = { role: '', username: '' };
      }
      return r.json().catch(function () { return { ok: false, code: 'NOT_LOGIN', msg: '未登录' }; })
        .then(function (j) { throw j; });
    }
    return r.json().then(function (j) {
      if (!j.ok) {
        if (j.code === 'MUST_CHANGE' && window.App) { App.needChangePassword(); }
        throw j;
      }
      return j.data;
    });
  }
  function done() { booting = false; }
  function get(url) {
    return fetch(url, { credentials: 'same-origin', headers: { 'X-Requested-With': 'XMLHttpRequest' } })
      .then(handle);
  }
  function post(url, body) {
    return fetch(url, {
      method: 'POST',
      credentials: 'same-origin',
      headers: { 'Content-Type': 'application/json', 'X-Requested-With': 'XMLHttpRequest' },
      body: body === undefined ? '{}' : JSON.stringify(body)
    }).then(handle);
  }
  function put(url, body) {
    return fetch(url, {
      method: 'PUT',
      credentials: 'same-origin',
      headers: { 'Content-Type': 'application/json', 'X-Requested-With': 'XMLHttpRequest' },
      body: body === undefined ? '{}' : JSON.stringify(body)
    }).then(handle);
  }
  function del(url) {
    return fetch(url, {
      method: 'DELETE',
      credentials: 'same-origin',
      headers: { 'X-Requested-With': 'XMLHttpRequest' }
    }).then(handle);
  }
  function upload(url, formData) {
    return fetch(url, {
      method: 'POST',
      credentials: 'same-origin',
      headers: { 'X-Requested-With': 'XMLHttpRequest' },
      body: formData
    }).then(handle);
  }
  function errMsg(e) {
    return (e && (e.msg || e.message)) || '操作失败';
  }
  return { get: get, post: post, put: put, del: del, upload: upload, errMsg: errMsg, done: done };
})();
