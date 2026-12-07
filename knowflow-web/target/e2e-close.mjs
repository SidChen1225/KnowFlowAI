import fs from 'node:fs';
const CDP = 'http://127.0.0.1:9222';
const APP = 'http://localhost:5173';
const API = 'http://localhost:8080/api/v1';
const seed = JSON.parse(fs.readFileSync('target/p71-close-seed.json', 'utf8').replace(/^\uFEFF/, ''));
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
  async function clickButton(text) {
    const rect = await evaluate(`(() => { const b=[...document.querySelectorAll('button')].find(b=>b.textContent.includes(${JSON.stringify(text)})); if(!b)return null; b.type='button'; const r=b.getBoundingClientRect(); return {x:r.x+r.width/2,y:r.y+r.height/2}; })()`);
    if (!rect) throw new Error(`button not found ${text}`);
    await send('Input.dispatchMouseEvent', { type: 'mousePressed', x: rect.x, y: rect.y, button: 'left', clickCount: 1 });
    await send('Input.dispatchMouseEvent', { type: 'mouseReleased', x: rect.x, y: rect.y, button: 'left', clickCount: 1 });
  }
  async function login(email) {
    await send('Page.navigate', { url: `${APP}/login` });
    await sleep(1600);
    await evaluate('localStorage.clear()');
    await send('Page.reload');
    await sleep(1600);
    await fill(`document.querySelector('input[placeholder="name@company.com"]')`, email);
    await fill(`document.querySelector('input[type="password"]')`, 'Test123456');
    await clickButton('登录工作台');
    await sleep(3500);
  }

  await send('Page.enable');
  await send('Runtime.enable');
  await send('Network.enable');
  await send('Emulation.setDeviceMetricsOverride', { width: 1440, height: 1200, deviceScaleFactor: 1, mobile: false });

  await login(seed.ownerEmail);
  await send('Page.navigate', { url: `${APP}/settings/apikeys` });
  await sleep(2200);
  const ownerKeys = await evaluate(`({
    text: document.body.innerText.slice(0, 2200),
    hasKey: document.body.innerText.includes('P71 Expiring Key'),
    hasActive: document.body.innerText.includes('有效'),
    hasDate: document.body.innerText.includes('2026-12-13'),
    dateInputs: document.querySelectorAll('input[placeholder="留空表示永不过期"]').length
  })`);
  console.log('OWNER_API_KEYS', ownerKeys);
  await clickButton('生成新密钥');
  await sleep(500);
  console.log('DATE_PICKER', await evaluate(`document.querySelectorAll('input[placeholder="留空表示永不过期"]').length`));
  await evaluate(`document.querySelector('.el-dialog__headerbtn')?.click()`);

  await send('Page.navigate', { url: `${APP}/members` });
  await sleep(2200);
  const ownerMembers = await evaluate(`({
    text: document.body.innerText.slice(0, 1800),
    ownerRow: [...document.querySelectorAll('tbody tr')].find(r=>r.innerText.includes(${JSON.stringify(seed.ownerEmail)}))?.innerText,
    adminRow: [...document.querySelectorAll('tbody tr')].find(r=>r.innerText.includes(${JSON.stringify(seed.adminEmail)}))?.innerText,
    ownerDisabledSelect: [...document.querySelectorAll('tbody tr')].find(r=>r.innerText.includes(${JSON.stringify(seed.ownerEmail)}))?.querySelector('.el-select')?.className,
    adminSelect: [...document.querySelectorAll('tbody tr')].find(r=>r.innerText.includes(${JSON.stringify(seed.adminEmail)}))?.querySelectorAll('.el-select').length,
    adminButtons: [...document.querySelectorAll('tbody tr')].find(r=>r.innerText.includes(${JSON.stringify(seed.adminEmail)}))?.querySelectorAll('button').length
  })`);
  console.log('OWNER_MEMBER_VIEW', JSON.stringify(ownerMembers, null, 2));

  await login(seed.adminEmail);
  const adminAccess = await evaluate(`localStorage.getItem('knowflow_access_token')`);
  const switched = await evaluate(`fetch('${API}/tenants/switch', {method:'POST', headers:{'Content-Type':'application/json','Authorization':'Bearer ' + ${JSON.stringify(adminAccess)}}, body: JSON.stringify({tenantId: ${JSON.stringify(seed.tenant)}})}).then(r=>({status:r.status, body:r.text()})).then(async x=>({status:x.status, body:await x.body}))`);
  console.log('ADMIN_SWITCH', switched.status);
  await evaluate(`localStorage.setItem('knowflow_tenant_id', ${JSON.stringify(String(seed.tenant))}); location.href='${APP}/members';`);
  await sleep(2800);
  const adminMembers = await evaluate(`({
    url: location.href,
    text: document.body.innerText.slice(0, 1800),
    ownerSelectDisabled: [...document.querySelectorAll('tbody tr')].find(r=>r.innerText.includes(${JSON.stringify(seed.ownerEmail)}))?.querySelector('.el-select')?.className,
    adminSelectDisabled: [...document.querySelectorAll('tbody tr')].find(r=>r.innerText.includes(${JSON.stringify(seed.adminEmail)}))?.querySelector('.el-select')?.className,
    actionButtons: [...document.querySelectorAll('tbody tr')].reduce((n,r)=>n+r.querySelectorAll('.action-link,.icon-btn').length,0)
  })`);
  console.log('ADMIN_MEMBER_VIEW', JSON.stringify(adminMembers, null, 2));
  const shot = await send('Page.captureScreenshot', { format: 'png', fromSurface: true });
  fs.writeFileSync('target/p71-close-members.png', Buffer.from(shot.data, 'base64'));

  console.log('BAD', JSON.stringify([...new Set(bad)]));
  console.log('ERRORS', JSON.stringify([...new Set(errors)]));
  ws.close();
}
main().catch((e) => { console.error('E2E_FAILED', e); process.exit(1); });
