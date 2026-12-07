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
    if (result.exceptionDetails) throw new Error(result.exceptionDetails.text);
    return result.result?.value;
  };
  console.log(await evaluate(`(() => {
    return {
      url: location.href,
      inputs: [...document.querySelectorAll('input')].map((i) => ({type:i.type, placeholder:i.placeholder, value:i.value, cls:i.className})),
      buttons: [...document.querySelectorAll('button')].map((b) => ({text:b.textContent.trim().slice(0,40), disabled:b.disabled, cls:b.className})),
      errors: [...document.querySelectorAll('.el-message, .el-form-item__error')].map((e) => e.textContent.trim())
    };
  })()`));
  ws.close();
}
main().catch((e) => { console.error(e); process.exit(1); });
