const CDP = 'http://127.0.0.1:9222';

async function main() {
  const targets = await (await fetch(`${CDP}/json/list`)).json();
  const target = targets.find((t) => t.type === 'page');
  const ws = new WebSocket(target.webSocketDebuggerUrl);
  let id = 1;
  const pending = new Map();
  const requests = [];
  ws.onmessage = (event) => {
    const message = JSON.parse(event.data);
    if (message.id && pending.has(message.id)) {
      const { resolve, reject } = pending.get(message.id);
      pending.delete(message.id);
      message.error ? reject(new Error(JSON.stringify(message.error))) : resolve(message.result);
      return;
    }
    if (message.method === 'Network.requestWillBeSent' && message.params.request.url.includes('/auth/')) {
      requests.push({ url: message.params.request.url, method: message.params.request.method, postData: message.params.request.postData });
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
  await send('Network.enable');

  async function fill(selector, value) {
    await evaluate(`(() => { const el = ${selector}; el.focus(); el.select(); })()`);
    await send('Input.dispatchKeyEvent', { type: 'keyDown', modifiers: 2, key: 'a', code: 'KeyA', windowsVirtualKeyCode: 65 });
    await send('Input.dispatchKeyEvent', { type: 'keyUp', modifiers: 2, key: 'a', code: 'KeyA', windowsVirtualKeyCode: 65 });
    await send('Input.insertText', { text: value });
  }

  await fill(`document.querySelector('input[placeholder="name@company.com"]')`, 'e2e_wj6dwe@example.com');
  await fill(`document.querySelector('input[type="password"]')`, 'Test123456');
  console.log('VALUES', await evaluate(`({email:document.querySelector('input[placeholder="name@company.com"]').value, pass:document.querySelector('input[type="password"]').value})`));
  const rect = await evaluate(`(() => { const b=[...document.querySelectorAll('button')].find(b=>b.textContent.includes('登录工作台')); const r=b.getBoundingClientRect(); return {x:r.x+r.width/2,y:r.y+r.height/2}; })()`);
  await send('Input.dispatchMouseEvent', { type: 'mousePressed', x: rect.x, y: rect.y, button: 'left', clickCount: 1 });
  await send('Input.dispatchMouseEvent', { type: 'mouseReleased', x: rect.x, y: rect.y, button: 'left', clickCount: 1 });
  await new Promise((r) => setTimeout(r, 4000));
  console.log('REQUESTS', requests);
  console.log('RESULT', await evaluate(`({url:location.href, token:localStorage.getItem('knowflow_access_token')?.slice(0,12), body:document.body.innerText.slice(0,600)})`));
  ws.close();
}
main().catch((e) => { console.error(e); process.exit(1); });
