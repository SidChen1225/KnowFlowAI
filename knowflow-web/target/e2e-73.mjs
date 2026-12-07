import fs from 'node:fs';
const CDP = 'http://127.0.0.1:9222';
const APP = 'http://localhost:5173';
const API = 'http://localhost:8080/api/v1';
const seed = JSON.parse(fs.readFileSync('target/p73-seed.json', 'utf8').replace(/^\uFEFF/, ''));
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
  await send('Page.enable'); await send('Runtime.enable'); await send('Network.enable');
  await send('Emulation.setDeviceMetricsOverride', { width: 1440, height: 1200, deviceScaleFactor: 1, mobile: false });

  await login();
  await send('Page.navigate', { url: `${APP}/settings/models` }); await sleep(2200);
  const before = await evaluate(`({
    hasTemperature: document.body.innerText.includes('Temperature'),
    hasMaxTokens: document.body.innerText.includes('最大输出 Token'),
    slider: document.querySelectorAll('.el-slider__runway').length,
    maxInput: [...document.querySelectorAll('.form-field')].find(f=>f.innerText.includes('最大输出 Token'))?.querySelector('input')?.value
  })`);
  console.log('BEFORE', before);

  const sliderRect = await evaluate(`(() => { const r=document.querySelector('.el-slider__runway').getBoundingClientRect(); return {x:r.x+r.width*0.8,y:r.y+r.height/2}; })()`);
  await clickAt(sliderRect);
  await sleep(300);
  await fill(`(() => { const f=[...document.querySelectorAll('.form-field')].find(f=>f.innerText.includes('最大输出 Token')); return f.querySelector('input'); })()`, '4096');
  await clickButton('保存模型配置');
  await sleep(1200);

  const saved = await evaluate(`(async () => {
    const token = localStorage.getItem('knowflow_access_token');
    const tenant = localStorage.getItem('knowflow_tenant_id');
    const r = await fetch('${API}/settings/models', {headers:{Authorization:'Bearer ' + token, 'X-Tenant-Id': tenant}});
    return (await r.json()).data;
  })()`);
  console.log('SAVED', { temperature: saved.llmTemperature, maxTokens: saved.llmMaxTokens, updatedAt: saved.updatedAt });

  await send('Page.reload'); await sleep(2200);
  const after = await evaluate(`({
    label: [...document.querySelectorAll('.form-label')].find(x=>x.innerText.includes('Temperature'))?.innerText,
    maxInput: [...document.querySelectorAll('.form-field')].find(f=>f.innerText.includes('最大输出 Token'))?.querySelector('input')?.value,
    hasSaved: document.body.innerText.includes('系统配置')
  })`);
  console.log('AFTER_RELOAD', after);
  const shot = await send('Page.captureScreenshot', { format: 'png', fromSurface: true });
  fs.writeFileSync('target/p73-settings.png', Buffer.from(shot.data, 'base64'));

  console.log('BAD', JSON.stringify([...new Set(bad)]));
  console.log('ERRORS', JSON.stringify([...new Set(errors)]));
  ws.close();
}
main().catch((e) => { console.error('E2E_FAILED', e); process.exit(1); });
