import fs from 'node:fs';
const CDP = 'http://127.0.0.1:9222';
const APP = 'http://localhost:5173';
const seed = JSON.parse(fs.readFileSync('target/p71-close-seed.json', 'utf8').replace(/^\uFEFF/, ''));
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const targets = await (await fetch(`${CDP}/json/list`)).json();
const target = targets.find((t) => t.type === 'page');
const ws = new WebSocket(target.webSocketDebuggerUrl);
let id = 1;
const pending = new Map();
const errors = [];
const bad = [];
ws.onmessage = (e) => {
  const m = JSON.parse(e.data);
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
  if (result.exceptionDetails) throw new Error(result.exceptionDetails.text);
  return result.result?.value;
};
async function fill(selector, value) {
  await evaluate(`(() => { const el=${selector}; el.focus(); el.select(); })()`);
  await send('Input.dispatchKeyEvent', { type: 'keyDown', modifiers: 2, key: 'a', code: 'KeyA', windowsVirtualKeyCode: 65 });
  await send('Input.dispatchKeyEvent', { type: 'keyUp', modifiers: 2, key: 'a', code: 'KeyA', windowsVirtualKeyCode: 65 });
  await send('Input.insertText', { text: value });
}
async function clickLogin() {
  const rect = await evaluate(`(() => { const b=[...document.querySelectorAll('button')].find(b=>b.textContent.includes('登录工作台')); if(!b)return null; b.type='button'; const r=b.getBoundingClientRect(); return {x:r.x+r.width/2,y:r.y+r.height/2}; })()`);
  if (!rect) throw new Error('login button missing');
  await send('Input.dispatchMouseEvent', { type: 'mousePressed', x: rect.x, y: rect.y, button: 'left', clickCount: 1 });
  await send('Input.dispatchMouseEvent', { type: 'mouseReleased', x: rect.x, y: rect.y, button: 'left', clickCount: 1 });
}
await send('Page.enable'); await send('Runtime.enable'); await send('Network.enable');
await send('Emulation.setDeviceMetricsOverride', { width: 1440, height: 1100, deviceScaleFactor: 1, mobile: false });
await send('Page.navigate', { url: `${APP}/login` }); await sleep(1600);
await evaluate('localStorage.clear()'); await send('Page.reload'); await sleep(1600);
await fill(`document.querySelector('input[placeholder="name@company.com"]')`, seed.ownerEmail);
await fill(`document.querySelector('input[type="password"]')`, 'Test123456');
await clickLogin(); await sleep(3800);
for (const route of ['/dashboard', '/knowledge', '/documents', '/chat', '/applications', '/usage', '/members', '/settings/models', '/settings/apikeys']) {
  await send('Page.navigate', { url: APP + route }); await sleep(1800);
  const info = await evaluate(`({url:location.href, title:document.title, isLogin:location.pathname==='/login', text:document.body.innerText.slice(0,200)})`);
  console.log(route, info.url, info.title, 'login=' + info.isLogin);
}
console.log('BAD', JSON.stringify([...new Set(bad)]));
console.log('ERRORS', JSON.stringify([...new Set(errors)]));
ws.close();
