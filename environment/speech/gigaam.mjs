// gigaam: speech to text with GigaAM v4 (Russian and English, with punctuation), on the phone's CPU.
import { parseArgs } from 'node:util';
import { decodeAudio, defaultModel, loadRecognizer, transcribe } from './lib.mjs';

const usage = `Usage: gigaam [options] FILE...
Writes what is said in each audio or video file. Russian and English, with punctuation.

  --model DIR      model folder (default: $GIGAAM_MODEL, set by the app)
  --threads N      CPU threads (default: 4)
  --segment S      longest piece in seconds; shorter pieces give finer subtitles (default: 20)
  --json           pieces with start and end times, as JSON
  --words          as --json, and each piece with its words and their times (for word-by-word captions)
  --srt            subtitles in SubRip format
`;

const { values, positionals } = parseArgs({
  allowPositionals: true,
  options: {
    model: { type: 'string' },
    threads: { type: 'string', default: '4' },
    segment: { type: 'string', default: '20' },
    json: { type: 'boolean', default: false },
    words: { type: 'boolean', default: false },
    srt: { type: 'boolean', default: false },
    help: { type: 'boolean', short: 'h', default: false },
  },
});
if (values.help || positionals.length === 0) {
  process.stdout.write(usage);
  process.exit(values.help ? 0 : 1);
}

const time = (seconds) => {
  const ms = Math.round(seconds * 1000);
  const pad = (n, width = 2) => String(n).padStart(width, '0');
  return `${pad(Math.floor(ms / 3600000))}:${pad(Math.floor(ms / 60000) % 60)}:${pad(Math.floor(ms / 1000) % 60)},${pad(ms % 1000, 3)}`;
};

const recognizer = loadRecognizer(values.model || defaultModel(), Number(values.threads));
const json = values.json || values.words;
const results = [];
for (const file of positionals) {
  const pieces = transcribe(recognizer, await decodeAudio(file), Number(values.segment), { words: values.words });
  if (json) {
    results.push({ file, pieces });
  } else if (values.srt) {
    process.stdout.write(pieces.map((p, i) => `${i + 1}\n${time(p.start)} --> ${time(p.end)}\n${p.text}\n`).join('\n'));
  } else {
    process.stdout.write(pieces.map((p) => p.text).join(' ') + '\n');
  }
}
if (json) process.stdout.write(JSON.stringify(results.length === 1 ? results[0] : results, null, 2) + '\n');
