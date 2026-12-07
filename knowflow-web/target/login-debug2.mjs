const CDP = 'http://127.0.0.1:9222';

async function main() {
  const targets = await (await fetch(`${CDP}/json/list`)).json();
  const target = targets.find((t) => t.type === 'page');
  const ws = new WebSocket(target.webSocketDebuggerUrl);
  let id = 1;
  const pending = new Map();
  ws.onmessage = (event) => {
    const message = JSON.parse(event.data);
    if (message.id && pending.has(message.id)) {
      const { resolve, reject } = pending.get(message.id);
      pending.delete(message.id);
      message.error ? reject(new Error(JSON.stringify(message.error))) : resolve(message.result);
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
  console.log('BEFORE', await evaluate(`({email:[...document.querySelectorAll('input')].find(i=>i.placeholder.includes('@')).value})`));
  console.log('FILL', await evaluate(`(() => {
    const inputs = [...document.querySelectorAll('input')];
    const email = inputs.find((i) => i.placeholder && i.placeholder.includes('@'));
    const password = inputs.find((i) => i.type === 'password');
    const setValue = (input, value) => {
      const setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
      setter.call(input, value);
      input.dispatchEvent(new Event('input', { bubbles: true }));
      input.dispatchEvent(new Event('change', { bubbles: true }));
    };
    setValue(email, 'e2e_wj6dwe@example.com');
    setValue(password, 'Test123456');
    const button = [...document.querySelectorAll('button')].find((b) => b.textContent.includes('登录工作台'));
    button.type = 'button';
    return { email: email.value, password: password.value, buttonType: button.type };
  })()`));
  console.log('AFTER_FILL', await evaluate(`({email:[...document.querySelectorAll('input')].find(i=>i.placeholder.includes('@')).value, pass:[...document.querySelectorAll('input')].find(i=>i.type==='password').value})`));
  console.log('CLICK', await evaluate(`(() => { const b=[...document.querySelectorAll('button')].find(b=>b.textContent.includes('登录工作台')); b.click(); return true; })()`));
  await new Promise((r) => setTimeout(r, 4000));
  console.log('AFTER_CLICK', await evaluate(`({url:location.href, body:document.body.innerText.slice(0,500), token:localStorage.getItem('knowflow_access_token')})`));
  ws.close();
}
main().catch((e) => { console.error(e); process.exit(1); });
