import fs from 'node:fs';
const CDP = 'http://127.0.0.1:9222';
const APP = 'http://localhost:5173';
const seed = JSON.parse(fs.readFileSync('target/p742-seed.json', 'utf8').replace(/^\uFEFF/, ''));
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

async function main() {
  const targets = await (await fetch(`${CDP}/json/list`)).json();
  const target = targets.find((t) => t.type === 'page');
  const ws = new WebSocket(target.webSocketDebuggerUrl);
  let id = 1;
  const pending = new Map();
  const errors = [];
  const bad = [];
  ws.onmessage = (event) => {
    const m = JSON.parse(event.data);
    if (m.id && pending.has(m.id)) {
      const w = pending.get(m.id); pending.delete(m.id);
      m.error ? w.reject(new Error(JSON.stringify(m.error))) : w.resolve(m.result);
      return;
    }
    if (m.method === 'Runtime.exceptionThrown') errors.push(m.params.exceptionDetails?.exception?.description || m.params.exceptionDetails?.text);
    if (m.method === 'Runtime.consoleAPICalled' && m.params.type === 'error') errors.push(m.params.args.map((a) => a.value || a.description || '').join(' '));
    if (m.method === 'Network.responseReceived' && m.params.response.status >= 400) bad.push(`${m.params.response.status} ${m.params.response.url}`);
  };
  await new Promise((res, rej) => { ws.onopen = res; ws.onerror = rej; });
  const send = (method, params = {}) => new Promise((res, rej) => { const i = id++; pending.set(i, { resolve: res, reject: rej }); ws.send(JSON.stringify({ id: i, method, params })); });
  const evaluate = async (expression) => {
    const result = await send('Runtime.evaluate', { expression, awaitPromise: true, returnByValue: true, userGesture: true });
    if (result.exceptionDetails) throw new Error(result.exceptionDetails.exception?.description || result.exceptionDetails.text);
    return result.result?.value;
  };
  async function fill(selector, value) {
    await evaluate(`(() => { const el=${selector}; el.focus(); el.select(); })()`);
    await send('Input.dispatchKeyEvent', { type: 'keyDown', modifiers: 2, key: 'a', code: 'KeyA', windowsVirtualKeyCode: 65 });
    await send('Input.dispatchKeyEvent', { type: 'keyUp', modifiers: 2, key: 'a', code: 'KeyA', windowsVirtualKeyCode: 65 });
    await send('Input.insertText', { text: value });
  }
  async function clickAt(rect) {
    await send('Input.dispatchMouseEvent', { type: 'mousePressed', x: rect.x, y: rect.y, button: 'left', clickCount: 1 });
    await send('Input.dispatchMouseEvent', { type: 'mouseReleased', x: rect.x, y: rect.y, button: 'left', clickCount: 1 });
  }
  async function clickButton(text) {
    const rect = await evaluate(`(() => { const b=[...document.querySelectorAll('button')].find(b=>b.textContent.includes(${JSON.stringify(text)})); if(!b)return null; b.type='button'; const r=b.getBoundingClientRect(); return {x:r.x+r.width/2,y:r.y+r.height/2}; })()`);
    if (!rect) throw new Error(`button not found ${text}`);
    await clickAt(rect);
  }
  async function login() {
    await send('Page.navigate', { url: `${APP}/login` });
    await sleep(1500);
    await evaluate('localStorage.clear()');
    await send('Page.reload');
    await sleep(1500);
    await fill(`document.querySelector('input[placeholder="name@company.com"]')`, seed.email);
    await fill(`document.querySelector('input[type="password"]')`, 'Test123456');
    await clickButton('登录工作台');
    await sleep(3000);
  }
  async function openCreate() {
    await clickButton('生成新密钥');
    await sleep(500);
  }
  async function dismissDialog() {
    await evaluate(`document.querySelector('.el-dialog__headerbtn')?.click()`);
    await sleep(400);
  }
  async function scopeLabels() {
    return await evaluate(`[...document.querySelectorAll('.el-dialog .el-checkbox')].map(x=>({text:x.innerText.trim(), checked:x.className.includes('is-checked')}))`);
  }
  await send('Page.enable'); await send('Runtime.enable'); await send('Network.enable');
  await send('Emulation.setDeviceMetricsOverride', { width: 1440, height: 1200, deviceScaleFactor: 1, mobile: false });

  await login();
  await send('Page.navigate', { url: `${APP}/settings/apikeys` }); await sleep(2000);
  await openCreate();
  console.log('DEFAULT_SCOPES', await scopeLabels());
  await evaluate(`document.querySelectorAll('.el-dialog .el-checkbox')[0].click()`);
  await evaluate(`document.querySelectorAll('.el-dialog .el-checkbox')[1].click()`);
  await sleep(300);
  await fill(`document.querySelector('.el-dialog input[maxlength="50"]')`, 'No Scope Key');
  await clickButton('生成密钥');
  await sleep(500);
  const warning = await evaluate(`document.body.innerText.includes('请至少选择一项 API Key 权限')`);
  console.log('NO_SCOPE_BLOCKED', warning);

  await evaluate(`document.querySelectorAll('.el-dialog .el-checkbox')[0].click()`);
  await fill(`document.querySelector('.el-dialog input[maxlength="50"]')`, 'Chat Only Key');
  await clickButton('生成密钥');
  await sleep(900);
  await clickButton('我已保存');
  await sleep(500);

  await openCreate();
  await evaluate(`document.querySelectorAll('.el-dialog .el-checkbox')[0].click()`);
  await fill(`document.querySelector('.el-dialog input[maxlength="50"]')`, 'Knowledge Only Key');
  await clickButton('生成密钥');
  await sleep(900);
  await clickButton('我已保存');
  await sleep(700);

  const rows = async () => await evaluate(`[...document.querySelectorAll('tbody tr')].map(r=>r.innerText)`);
  console.log('ROWS', await rows());
  await send('Page.reload'); await sleep(2200);
  const afterReload = await rows();
  console.log('ROWS_AFTER_RELOAD', afterReload);
  const shot = await send('Page.captureScreenshot', { format: 'png', fromSurface: true });
  fs.writeFileSync('target/p742-scopes.png', Buffer.from(shot.data, 'base64'));

  console.log('BAD', JSON.stringify([...new Set(bad)]));
  console.log('ERRORS', JSON.stringify([...new Set(errors)]));
  ws.close();
}
main().catch((e) => { console.error('E2E_FAILED', e); process.exit(1); });
