const CDP = 'http://127.0.0.1:9222';
const APP = 'http://localhost:5173';
const API = 'http://localhost:8080/api/v1';

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

async function register() {
  const suffix = Math.random().toString(36).slice(2, 8);
  const username = `e2e_${suffix}`;
  const email = `${username}@example.com`;
  const response = await fetch(`${API}/auth/register`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({
      username,
      email,
      password: 'Test123456',
      companyName: 'E2E 星辰科技',
      displayName: 'E2E 管理员',
    }),
  });
  const body = await response.json();
  if (!response.ok) throw new Error(`register failed ${response.status} ${JSON.stringify(body)}`);
  return {
    username,
    email,
    password: 'Test123456',
    token: body.data.accessToken,
    tenantId: String(body.data.workspaces[0].id),
  };
}

async function seed(user) {
  const headers = {
    Authorization: `Bearer ${user.token}`,
    'X-Tenant-Id': user.tenantId,
    'Content-Type': 'application/json',
  };
  const kbResponse = await fetch(`${API}/knowledge-bases`, {
    method: 'POST',
    headers,
    body: JSON.stringify({
      name: 'E2E 制度知识库',
      description: '前端真实联调种子数据',
      visibility: 'ALL',
      chunkSize: 512,
      chunkOverlap: 64,
    }),
  });
  const kb = await kbResponse.json();
  if (!kbResponse.ok) throw new Error(`kb failed ${JSON.stringify(kb)}`);
  const kbId = kb.data.id;

  const form = new FormData();
  form.append('file', new Blob([
    'Refund policy: customers can request a refund within 7 days of purchase. Refunds are returned within 5 business days. Contact support@example.com for help.'
  ], { type: 'text/plain' }), 'refund-policy.txt');
  const upload = await fetch(`${API}/knowledge-bases/${kbId}/documents`, {
    method: 'POST',
    headers: {
      Authorization: `Bearer ${user.token}`,
      'X-Tenant-Id': user.tenantId,
    },
    body: form,
  });
  const uploaded = await upload.json();
  if (!upload.ok) throw new Error(`upload failed ${JSON.stringify(uploaded)}`);
  const documentId = uploaded.data.id;
  for (let i = 0; i < 60; i++) {
    await sleep(250);
    const status = await fetch(`${API}/documents/${documentId}/status`, {
      headers: { Authorization: `Bearer ${user.token}`, 'X-Tenant-Id': user.tenantId },
    }).then((r) => r.json());
    if (status.data?.status === 'COMPLETED') break;
  }

  const appResponse = await fetch(`${API}/applications`, {
    method: 'POST',
    headers,
    body: JSON.stringify({
      name: 'E2E 售后助手',
      type: 'CUSTOMER_SUPPORT',
      description: '前端真实联调应用',
      systemPrompt: 'Use the refund policy documents.',
      llmModel: 'local-extractive',
      rerankModel: 'local-lexical',
      knowledgeBaseIds: [kbId],
    }),
  });
  const app = await appResponse.json();
  if (!appResponse.ok) throw new Error(`app failed ${JSON.stringify(app)}`);
  await fetch(`${API}/applications/${app.data.id}/publish`, {
    method: 'PATCH',
    headers: { Authorization: `Bearer ${user.token}`, 'X-Tenant-Id': user.tenantId },
  });
  return { kbId, documentId, applicationId: app.data.id };
}

async function main() {
  const user = await register();
  const seedData = await seed(user);
  console.log('SEED', JSON.stringify(seedData));

  const targets = await (await fetch(`${CDP}/json/list`)).json();
  const target = targets.find((t) => t.type === 'page');
  const ws = new WebSocket(target.webSocketDebuggerUrl);
  let nextId = 1;
  const pending = new Map();
  const errors = [];
  const badResponses = [];

  ws.onmessage = (event) => {
    const message = JSON.parse(event.data);
    if (message.id) {
      const waiter = pending.get(message.id);
      if (waiter) {
        pending.delete(message.id);
        message.error ? waiter.reject(new Error(JSON.stringify(message.error))) : waiter.resolve(message.result);
      }
      return;
    }
    if (message.method === 'Runtime.exceptionThrown') {
      errors.push(message.params.exceptionDetails?.exception?.description || message.params.exceptionDetails?.text || 'exception');
    }
    if (message.method === 'Runtime.consoleAPICalled' && message.params.type === 'error') {
      errors.push(message.params.args.map((arg) => arg.value || arg.description || '').join(' '));
    }
    if (message.method === 'Network.responseReceived') {
      const response = message.params.response;
      if (response.status >= 400) badResponses.push(`${response.status} ${response.url}`);
    }
  };

  await new Promise((resolve, reject) => {
    ws.onopen = resolve;
    ws.onerror = reject;
  });

  function send(method, params = {}) {
    return new Promise((resolve, reject) => {
      const id = nextId++;
      pending.set(id, { resolve, reject });
      ws.send(JSON.stringify({ id, method, params }));
    });
  }

  async function evaluate(expression) {
    const result = await send('Runtime.evaluate', {
      expression,
      awaitPromise: true,
      returnByValue: true,
      userGesture: true,
    });
    if (result.exceptionDetails) {
      throw new Error(result.exceptionDetails.exception?.description || result.exceptionDetails.text);
    }
    return result.result?.value;
  }

  async function fill(selector, value) {
    await evaluate(`(() => { const el = ${selector}; el.focus(); el.select(); })()`);
    await send('Input.dispatchKeyEvent', { type: 'keyDown', modifiers: 2, key: 'a', code: 'KeyA', windowsVirtualKeyCode: 65 });
    await send('Input.dispatchKeyEvent', { type: 'keyUp', modifiers: 2, key: 'a', code: 'KeyA', windowsVirtualKeyCode: 65 });
    await send('Input.insertText', { text: value });
  }

  async function navigate(url, wait = 2200) {
    await send('Page.navigate', { url });
    await sleep(wait);
    return evaluate('({url: location.href, title: document.title, text: document.body.innerText.slice(0, 1400)})');
  }

  await send('Page.enable');
  await send('Runtime.enable');
  await send('Network.enable');
  await send('Emulation.setDeviceMetricsOverride', { width: 1440, height: 1000, deviceScaleFactor: 1, mobile: false });

  await navigate(`${APP}/login`, 1800);
  await evaluate('localStorage.clear()');
  await send('Page.reload');
  await sleep(1800);
  await fill(`document.querySelector('input[placeholder="name@company.com"]')`, user.email);
  await fill(`document.querySelector('input[type="password"]')`, user.password);
  await evaluate(`(() => { const b=[...document.querySelectorAll('button')].find(b=>b.textContent.includes('登录工作台')); if (b) b.type='button'; return !!b; })()`);
  const rect = await evaluate(`(() => { const b=[...document.querySelectorAll('button')].find(b=>b.textContent.includes('登录工作台')); const r=b.getBoundingClientRect(); return {x:r.x+r.width/2,y:r.y+r.height/2}; })()`);
  await send('Input.dispatchMouseEvent', { type: 'mousePressed', x: rect.x, y: rect.y, button: 'left', clickCount: 1 });
  await send('Input.dispatchMouseEvent', { type: 'mouseReleased', x: rect.x, y: rect.y, button: 'left', clickCount: 1 });
  await sleep(4500);

  const afterLogin = await evaluate(`({
    url: location.href,
    title: document.title,
    body: document.body.innerText.slice(0, 1500),
    token: localStorage.getItem('knowflow_access_token')?.slice(0, 12),
    tenant: localStorage.getItem('knowflow_tenant_id'),
    user: localStorage.getItem('knowflow_user')
  })`);
  console.log('LOGIN', JSON.stringify({ url: afterLogin.url, title: afterLogin.title, token: afterLogin.token, tenant: afterLogin.tenant, user: JSON.parse(afterLogin.user || 'null')?.name }, null, 2));
  console.log('LOGIN_BODY', afterLogin.body.slice(0, 800).replace(/\n+/g, ' | '));

  const routes = [
    ['/dashboard', 2500],
    ['/knowledge', 2200],
    ['/documents', 2500],
    ['/chat', 2200],
    ['/applications', 2000],
    ['/usage', 2200],
    ['/members', 2000],
    ['/settings/models', 2200],
    ['/settings/apikeys', 2200],
    ['/settings/notifications', 1800],
  ];
  for (const [route, wait] of routes) {
    const page = await navigate(APP + route, wait);
    console.log(`PAGE ${route}`, JSON.stringify({ url: page.url, title: page.title }));
    console.log('TEXT', page.text.slice(0, 500).replace(/\n+/g, ' | '));
  }

  await send('Page.navigate', { url: `${APP}/dashboard` });
  await sleep(1800);
  const shot = await send('Page.captureScreenshot', { format: 'png', fromSurface: true });
  const fs = await import('node:fs');
  fs.writeFileSync('target/e2e-dashboard.png', Buffer.from(shot.data, 'base64'));

  console.log('BAD_RESPONSES', JSON.stringify([...new Set(badResponses)], null, 2));
  console.log('JS_ERRORS', JSON.stringify([...new Set(errors)], null, 2));
  ws.close();
}

main().catch((error) => {
  console.error('E2E_FAILED', error);
  process.exit(1);
});
