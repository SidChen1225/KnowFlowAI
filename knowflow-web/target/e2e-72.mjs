import fs from 'node:fs';
const CDP = 'http://127.0.0.1:9222';
const APP = 'http://localhost:5173';
const seed = JSON.parse(fs.readFileSync('target/p72-seed.json', 'utf8').replace(/^\uFEFF/, ''));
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
    await sleep(1500);
    await evaluate('localStorage.clear()');
    await send('Page.reload');
    await sleep(1500);
    await fill(`document.querySelector('input[placeholder="name@company.com"]')`, email);
    await fill(`document.querySelector('input[type="password"]')`, 'Test123456');
    await clickButton('登录工作台');
    await sleep(3000);
  }
  await send('Page.enable'); await send('Runtime.enable'); await send('Network.enable');
  await send('Emulation.setDeviceMetricsOverride', { width: 1440, height: 1200, deviceScaleFactor: 1, mobile: false });

  await login(seed.ownerEmail);
  await send('Page.navigate', { url: `${APP}/members` }); await sleep(2200);
  const ownerView = await evaluate(`({
    hasDeptColumn: document.body.innerText.includes('所属部门'),
    hasQuality: document.body.innerText.includes('Quality Dept'),
    memberRow: [...document.querySelectorAll('tbody tr')].find(r=>r.innerText.includes(${JSON.stringify(seed.memberEmail)}))?.innerText,
    deptSelect: [...document.querySelectorAll('tbody tr')].find(r=>r.innerText.includes(${JSON.stringify(seed.memberEmail)}))?.querySelector('.el-select')?.className
  })`);
  console.log('OWNER_MEMBERS', JSON.stringify(ownerView, null, 2));
  await clickButton('部门管理'); await sleep(700);
  const deptDialog = await evaluate(`({
    hasQuality: document.body.innerText.includes('Quality Dept'),
    hasCreate: document.body.innerText.includes('创建部门'),
    inputs: document.querySelectorAll('input[placeholder="新部门名称"]').length
  })`);
  console.log('DEPT_DIALOG', deptDialog);
  const deptName = `Finance ${Date.now().toString().slice(-5)}`;
  await fill(`document.querySelector('input[placeholder="新部门名称"]')`, deptName);
  await clickButton('创建部门'); await sleep(900);
  console.log('DEPT_CREATED', await evaluate(`document.body.innerText.includes(${JSON.stringify(deptName)})`));
  await evaluate(`document.querySelector('.el-dialog__headerbtn')?.click()`);
  await sleep(400);

  await send('Page.navigate', { url: `${APP}/knowledge` }); await sleep(2200);
  console.log('OWNER_KB', await evaluate(`document.body.innerText.includes(${JSON.stringify(seed.kbName)})`));
  await clickButton('创建知识库'); await sleep(600);
  const createForm = await evaluate(`({
    hasPermission: document.body.innerText.includes('访问权限控制'),
    hasDepartmentOption: document.body.innerText.includes('仅指定部门'),
    hasDepartmentField: document.body.innerText.includes('授权部门'),
    departmentInputs: document.querySelectorAll('.el-dialog input').length
  })`);
  console.log('KB_FORM', createForm);
  await clickButton('仅指定部门'); await sleep(400);
  console.log('KB_DEPT_FIELD', await evaluate(`document.body.innerText.includes('授权部门')`));
  await evaluate(`document.querySelector('.el-dialog__headerbtn')?.click()`);

  await login(seed.memberEmail);
  const memberToken = await evaluate(`localStorage.getItem('knowflow_access_token')`);
  await evaluate(`fetch('http://localhost:8080/api/v1/tenants/switch', {method:'POST', headers:{'Content-Type':'application/json','Authorization':'Bearer ' + ${JSON.stringify(memberToken)}}, body: JSON.stringify({tenantId: ${JSON.stringify(seed.tenant)}})}).then(r=>r.text())`);
  await evaluate(`localStorage.setItem('knowflow_tenant_id', ${JSON.stringify(String(seed.tenant))}); location.href='${APP}/knowledge';`);
  await sleep(3000);
  const memberView = await evaluate(`({
    hasKb: document.body.innerText.includes(${JSON.stringify(seed.kbName)}),
    text: document.body.innerText.slice(0, 900)
  })`);
  console.log('MEMBER_KB', JSON.stringify(memberView, null, 2));
  const shot = await send('Page.captureScreenshot', { format: 'png', fromSurface: true });
  fs.writeFileSync('target/p72-member-kb.png', Buffer.from(shot.data, 'base64'));

  console.log('BAD', JSON.stringify([...new Set(bad)]));
  console.log('ERRORS', JSON.stringify([...new Set(errors)]));
  ws.close();
}
main().catch((e) => { console.error('E2E_FAILED', e); process.exit(1); });
