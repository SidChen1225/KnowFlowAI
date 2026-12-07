const fs = await import('node:fs');
const CDP = 'http://127.0.0.1:9222';
const APP = 'http://localhost:5173';
const API = 'http://localhost:8080/api/v1';
const seed = JSON.parse(fs.readFileSync('target/p71-seed.json', 'utf8').replace(/^\uFEFF/, ''));
const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

async function login() {
  const response = await fetch(`${API}/auth/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ account: seed.ownerEmail, password: 'Test123456' }),
  });
  const body = await response.json();
  if (!response.ok) throw new Error(`login failed ${JSON.stringify(body)}`);
  return body.data;
}

async function main() {
  const owner = await login();
  const keyRequest = await fetch(`${API}/knowledge-bases`, {
    headers: { Authorization: `Bearer ${seed.keySecret}` },
  });
  console.log('API_KEY_GET_KB', keyRequest.status);
  const keyList = await fetch(`${API}/settings/api-keys`, {
    headers: {
      Authorization: `Bearer ${owner.accessToken}`,
      'X-Tenant-Id': String(seed.tenant),
    },
  }).then((r) => r.json());
  console.log('API_KEY_STATS', JSON.stringify(keyList.data[0], null, 2));

  const targets = await (await fetch(`${CDP}/json/list`)).json();
  const target = targets.find((t) => t.type === 'page');
  const ws = new WebSocket(target.webSocketDebuggerUrl);
  let id = 1;
  const pending = new Map();
  const errors = [];
  const bad = [];
  ws.onmessage = (event) => {
    const message = JSON.parse(event.data);
    if (message.id && pending.has(message.id)) {
      const waiter = pending.get(message.id);
      pending.delete(message.id);
      message.error ? waiter.reject(new Error(JSON.stringify(message.error))) : waiter.resolve(message.result);
      return;
    }
    if (message.method === 'Runtime.exceptionThrown') {
      errors.push(message.params.exceptionDetails?.exception?.description || message.params.exceptionDetails?.text || 'exception');
    }
    if (message.method === 'Runtime.consoleAPICalled' && message.params.type === 'error') {
      errors.push(message.params.args.map((a) => a.value || a.description || '').join(' '));
    }
    if (message.method === 'Network.responseReceived') {
      const response = message.params.response;
      if (response.status >= 400) bad.push(`${response.status} ${response.url}`);
    }
  };
  await new Promise((resolve, reject) => { ws.onopen = resolve; ws.onerror = reject; });
  const send = (method, params = {}) => new Promise((resolve, reject) => {
    const requestId = id++;
    pending.set(requestId, { resolve, reject });
    ws.send(JSON.stringify({ id: requestId, method, params }));
  });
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
  async function clickText(text) {
    const rect = await evaluate(`(() => {
      const el=[...document.querySelectorAll('button')].find(b=>b.textContent.includes(${JSON.stringify(text)}));
      if (!el) return null;
      el.type='button';
      const r=el.getBoundingClientRect();
      return {x:r.x+r.width/2,y:r.y+r.height/2};
    })()`);
    if (!rect) throw new Error(`button not found: ${text}`);
    await send('Input.dispatchMouseEvent', { type: 'mousePressed', x: rect.x, y: rect.y, button: 'left', clickCount: 1 });
    await send('Input.dispatchMouseEvent', { type: 'mouseReleased', x: rect.x, y: rect.y, button: 'left', clickCount: 1 });
  }

  await send('Page.enable');
  await send('Runtime.enable');
  await send('Network.enable');
  await send('Emulation.setDeviceMetricsOverride', { width: 1440, height: 1000, deviceScaleFactor: 1, mobile: false });
  await send('Page.navigate', { url: `${APP}/login` });
  await sleep(1800);
  await evaluate('localStorage.clear()');
  await send('Page.reload');
  await sleep(1800);
  await fill(`document.querySelector('input[placeholder="name@company.com"]')`, seed.ownerEmail);
  await fill(`document.querySelector('input[type="password"]')`, 'Test123456');
  await clickText('登录工作台');
  await sleep(4500);

  const afterLogin = await evaluate(`({url:location.href, text:document.body.innerText.slice(0,1600)})`);
  console.log('LOGIN', afterLogin.url);
  console.log('OWNER_LABEL', afterLogin.text.includes('所有者'));

  await send('Page.navigate', { url: `${APP}/members` });
  await sleep(2500);
  const before = await evaluate(`({
    rows:[...document.querySelectorAll('tbody tr')].map(r=>r.innerText.replace(/\\n+/g,' | ')),
    text:document.body.innerText.slice(0,1800)
  })`);
  console.log('MEMBER_ROWS', JSON.stringify(before.rows, null, 2));

  const targetRow = await evaluate(`(() => {
    const row=[...document.querySelectorAll('tbody tr')].find(r=>r.innerText.includes(${JSON.stringify(seed.memberEmail)}));
    if (!row) return null;
    const button=[...row.querySelectorAll('button')].find(b=>b.textContent.includes('禁用'));
    if (!button) return null;
    button.type='button';
    const r=button.getBoundingClientRect();
    return {x:r.x+r.width/2,y:r.y+r.height/2};
  })()`);
  if (!targetRow) throw new Error('member disable button not found');
  await send('Input.dispatchMouseEvent', { type: 'mousePressed', x: targetRow.x, y: targetRow.y, button: 'left', clickCount: 1 });
  await send('Input.dispatchMouseEvent', { type: 'mouseReleased', x: targetRow.x, y: targetRow.y, button: 'left', clickCount: 1 });
  await sleep(700);
  console.log('CONFIRM_DIALOG', await evaluate(`document.body.innerText.includes('确认停用成员')`));
  await clickText('停用成员');
  await sleep(2500);

  const after = await evaluate(`({
    url:location.href,
    rows:[...document.querySelectorAll('tbody tr')].map(r=>r.innerText.replace(/\\n+/g,' | ')),
    text:document.body.innerText.slice(0,1800)
  })`);
  console.log('AFTER_STATUS_ROWS', JSON.stringify(after.rows, null, 2));
  console.log('DISABLED_VISIBLE', after.text.includes('已禁用'));
  const shot = await send('Page.captureScreenshot', { format: 'png', fromSurface: true });
  fs.writeFileSync('target/p71-members.png', Buffer.from(shot.data, 'base64'));

  console.log('BAD', JSON.stringify([...new Set(bad)]));
  console.log('ERRORS', JSON.stringify([...new Set(errors)]));
  ws.close();
}
main().catch((e) => { console.error('E2E_FAILED', e); process.exit(1); });
