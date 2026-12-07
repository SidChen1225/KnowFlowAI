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
      return;
    }
    if (message.method === 'Log.entryAdded') console.log('LOG', message.params.entry.level, message.params.entry.text);
    if (message.method === 'Runtime.consoleAPICalled') console.log('CONSOLE', message.params.type, message.params.args.map((a) => a.value || a.description).join(' '));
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
  await send('Log.enable');
  await send('Runtime.enable');
  const direct = await evaluate(`fetch('http://localhost:8080/api/v1/auth/login', {method:'POST', headers:{'Content-Type':'application/json'}, body: JSON.stringify({account:'e2e_wj6dwe@example.com', password:'Test123456'})}).then(async r => ({status:r.status, text:(await r.text()).slice(0,300)})).catch(e => ({error:String(e)}))`);
  console.log('DIRECT', direct);
  ws.close();
}
main().catch((e) => { console.error(e); process.exit(1); });
