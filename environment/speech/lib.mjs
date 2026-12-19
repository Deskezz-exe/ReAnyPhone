// GigaAM speech recognition through sherpa-onnx, shared by the gigaam command and the app's speech server.
import { spawn } from 'node:child_process';
import { existsSync } from 'node:fs';
import { createRequire } from 'node:module';
import path from 'node:path';

const require = createRequire(import.meta.url);
const sherpa = require('sherpa-onnx-node');

export const SAMPLE_RATE = 16000;
const MODEL_FILES = ['encoder.int8.onnx', 'decoder.onnx', 'joiner.onnx', 'tokens.txt'];

/** The model the app downloaded, as /etc/reanyphone/env names it. */
export function defaultModel() {
  return process.env.GIGAAM_MODEL || '/root/.local/share/gigaam/v4-ru-en';
}

export function loadRecognizer(dir, threads) {
  const file = (name) => path.join(dir, name);
  for (const name of MODEL_FILES) {
    if (!existsSync(file(name))) {
      throw new Error(`No GigaAM model in ${dir} (${name} is missing). Download it on the app's home screen.`);
    }
  }
  return new sherpa.OfflineRecognizer({
    featConfig: { sampleRate: SAMPLE_RATE, featureDim: 64 },
    modelConfig: {
      transducer: { encoder: file('encoder.int8.onnx'), decoder: file('decoder.onnx'), joiner: file('joiner.onnx') },
      tokens: file('tokens.txt'),
      numThreads: threads,
      provider: 'cpu',
      debug: 0,
      modelType: 'nemo_transducer',
    },
    decodingMethod: 'greedy_search',
  });
}

/**
 * Cuts long audio into pieces of at most [maxSeconds]: the model is trained on short utterances. Each cut
 * falls on the quietest moment of the last few seconds before the limit, so that words stay whole.
 */
export function segments(samples, maxSeconds = 20) {
  const max = Math.max(2, maxSeconds) * SAMPLE_RATE;
  const look = Math.min(5 * SAMPLE_RATE, Math.floor(max / 2));
  const frame = SAMPLE_RATE / 10;
  const out = [];
  let start = 0;
  while (samples.length - start > max) {
    let cut = start + max;
    let quietest = Infinity;
    for (let f = start + max - look; f + frame <= start + max; f += frame / 2) {
      let energy = 0;
      for (let i = f; i < f + frame; i++) energy += samples[i] * samples[i];
      if (energy < quietest) {
        quietest = energy;
        cut = f + frame / 2;
      }
    }
    out.push([start, cut]);
    start = cut;
  }
  if (samples.length > start) out.push([start, samples.length]);
  return out;
}

/**
 * Recognizes 16 kHz mono [samples]; returns the pieces with their times in seconds. With [words], each piece
 * also has its words, each with its own start and end.
 */
export function transcribe(recognizer, samples, maxSeconds, { words = false } = {}) {
  return segments(samples, maxSeconds)
    .map(([from, to]) => {
      const stream = recognizer.createStream();
      stream.acceptWaveform({ sampleRate: SAMPLE_RATE, samples: samples.subarray(from, to) });
      recognizer.decode(stream);
      const result = recognizer.getResult(stream);
      const piece = { start: from / SAMPLE_RATE, end: to / SAMPLE_RATE, text: result.text.trim() };
      if (words) piece.words = wordTimes(result, piece.start, piece.end);
      return piece;
    })
    .filter((piece) => piece.text);
}

/**
 * The words of one recognized piece that starts at [offset] seconds. The model gives a time for every token,
 * and a token that starts with a space starts a new word. It gives no ends: a word ends just before the next
 * one, at most 0.3 s after its last token.
 */
export function wordTimes(result, offset, pieceEnd) {
  const words = [];
  (result.tokens || []).forEach((token, i) => {
    const time = offset + (result.timestamps?.[i] ?? 0);
    if (token.startsWith(' ') || words.length === 0) {
      words.push({ text: token.trim(), start: time, last: time });
    } else {
      words[words.length - 1].text += token;
      words[words.length - 1].last = time;
    }
  });
  const round = (seconds) => Math.round(seconds * 1000) / 1000;
  return words
    .map((word, k) => {
      const next = k + 1 < words.length ? words[k + 1].start - 0.02 : pieceEnd;
      const end = Math.max(word.last + 0.08, Math.min(word.last + 0.3, next));
      return { text: word.text, start: round(word.start), end: round(end) };
    })
    .filter((word) => word.text);
}

/** Any audio or video file ffmpeg reads, as 16 kHz mono samples. */
export function decodeAudio(file) {
  return new Promise((resolve, reject) => {
    const ffmpeg = spawn(
      'ffmpeg',
      ['-nostdin', '-v', 'error', '-i', file, '-vn', '-ac', '1', '-ar', String(SAMPLE_RATE), '-f', 'f32le', '-'],
      { stdio: ['ignore', 'pipe', 'pipe'] },
    );
    const chunks = [];
    let errors = '';
    ffmpeg.stdout.on('data', (chunk) => chunks.push(chunk));
    ffmpeg.stderr.on('data', (chunk) => (errors += chunk));
    ffmpeg.on('error', reject);
    ffmpeg.on('close', (code) => {
      if (code !== 0) return reject(new Error(`ffmpeg could not read ${file}: ${errors.trim()}`));
      const data = Buffer.concat(chunks);
      const bytes = new Uint8Array(data.length - (data.length % 4));
      bytes.set(data.subarray(0, bytes.length));
      resolve(new Float32Array(bytes.buffer));
    });
  });
}

/** Samples of a 16 kHz mono 16-bit WAV file, which is what the app records. */
export function parseWav(buffer) {
  if (buffer.toString('ascii', 0, 4) !== 'RIFF' || buffer.toString('ascii', 8, 12) !== 'WAVE') {
    throw new Error('Not a WAV file');
  }
  let offset = 12;
  let format = null;
  while (offset + 8 <= buffer.length) {
    const id = buffer.toString('ascii', offset, offset + 4);
    const size = buffer.readUInt32LE(offset + 4);
    const body = offset + 8;
    if (id === 'fmt ') {
      format = {
        code: buffer.readUInt16LE(body),
        channels: buffer.readUInt16LE(body + 2),
        rate: buffer.readUInt32LE(body + 4),
        bits: buffer.readUInt16LE(body + 14),
      };
    } else if (id === 'data') {
      if (!format || format.code !== 1 || format.bits !== 16 || format.channels !== 1 || format.rate !== SAMPLE_RATE) {
        throw new Error('Expected 16 kHz mono 16-bit PCM');
      }
      const count = Math.floor(Math.min(size, buffer.length - body) / 2);
      const samples = new Float32Array(count);
      for (let i = 0; i < count; i++) samples[i] = buffer.readInt16LE(body + 2 * i) / 32768;
      return samples;
    }
    offset = body + size + (size & 1);
  }
  throw new Error('WAV file without data');
}
