// The app's speech server: keeps a GigaAM model in memory and turns recorded WAV into text.
//   POST /inference  body: 16 kHz mono 16-bit WAV  ->  {"text": "..."}
// The app stops it after a while without requests, which gives the memory back.
import http from 'node:http';
import { parseArgs } from 'node:util';
import { defaultModel, loadRecognizer, parseWav, transcribe } from './lib.mjs';

const { values } = parseArgs({
  options: {
    host: { type: 'string', default: '127.0.0.1' },
    port: { type: 'string', default: '8179' },
    model: { type: 'string' },
    threads: { type: 'string', default: '4' },
  },
});

const recognizer = loadRecognizer(values.model || defaultModel(), Number(values.threads));

const send = (response, code, body) => {
  response.writeHead(code, { 'content-type': 'application/json' });
  response.end(JSON.stringify(body));
};

http
  .createServer((request, response) => {
    if (request.method === 'GET' && request.url === '/health') return send(response, 200, { status: 'ok' });
    if (request.method !== 'POST' || request.url !== '/inference') return send(response, 404, { error: 'not found' });
    const chunks = [];
    request.on('data', (chunk) => chunks.push(chunk));
    request.on('end', () => {
      try {
        const pieces = transcribe(recognizer, parseWav(Buffer.concat(chunks)));
        send(response, 200, { text: pieces.map((p) => p.text).join(' ') });
      } catch (e) {
        send(response, 400, { error: String(e.message || e) });
      }
    });
  })
  .listen(Number(values.port), values.host, () => console.log(`gigaam server: http://${values.host}:${values.port}`));
