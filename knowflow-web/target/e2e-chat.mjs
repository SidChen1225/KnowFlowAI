const CDP = 'http://127.0.0.1:9222';
const APP = 'http://localhost:5173';

async function main() {
  const targets = await (await fetch(`${CDP}/json/list`)).json();
  const target = targets.find((t) => t.type === 'page');
  const ws = new WebSocket(target.webSocketDebuggerUrl);
  let id = 1;
  const pending = new Map();
  const sse = [];
  ws.onmessage = (event) => {
    const message = JSON.parse(event.data);
    if (message.id && pending.has(message.id)) {
      const { resolve, reject } = pending.get(message.id);
      pending.delete(message.id);
      message.error ? reject(new Error(JSON.stringify(message.error))) : resolve(message.result);
      return;
    }
    if (message.method === 'Network.responseReceived' && message.params.response.url.includes('/chat/stream')) {
      sse.push({ status: message.params.response.status, url: message.params.response.url });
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
  await send('Page.navigate', { url: `${APP}/chat` });
  await new Promise((r) => setTimeout(r, 2500));
  console.log('CHAT_DOM', await evaluate(`({
    textareas: [...document.querySelectorAll('textarea')].map((t)=>({ph:t.placeholder, cls:t.className})),
    inputs: [...document.querySelectorAll('input')].map((i)=>({ph:i.placeholder, cls:i.className})),
    buttons: [...document.querySelectorAll('button')].slice(-8).map((b)=>({text:b.textContent.trim().slice(0,30), cls:b.className}))
  })`));
  const selector = `document.querySelector('textarea')`;
  await evaluate(`(() => { const el = ${selector}; el.focus(); return true; })()`);
  await send('Input.insertText', { text: '退款政策是什么？' });
  console.log('VALUE', await evaluate(`${selector}.value`));
  await send('Input.dispatchKeyEvent', { type: 'keyDown', key: 'Enter', code: 'Enter', windowsVirtualKeyCode: 13 });
  await send('Input.dispatchKeyEvent', { type: 'keyUp', key: 'Enter', code: 'Enter', windowsVirtualKeyCode: 13 });
  await new Promise((r) => setTimeout(r, 9000));
  console.log('SSE', sse);
  console.log('RESULT', await evaluate(`({url:location.href, text:document.body.innerText.slice(-1600), messages:document.querySelectorAll('.message, .chat-message').length})`));
  const shot = await send('Page.captureScreenshot', { format: 'png', fromSurface: true });
  const fs = await import('node:fs');
  fs.writeFileSync('target/e2e-chat.png', Buffer.from(shot.data, 'base64'));
  ws.close();
}
main().catch((e) => { console.error(e); process.exit(1); });
