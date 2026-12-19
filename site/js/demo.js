// A browser copy of the ReAnyPhone app. Nothing here talks to a server:
// every agent reply is a prerecorded script.
import { ICONS } from './icons.js';
import { STRINGS } from './strings.js';

const AGENTS = {
  opencode: { name: 'OpenCode', img: 'img/agent_opencode.png', bin: 'opencode' },
  claude: { name: 'Claude Code', img: 'img/agent_claude.png', bin: 'claude' },
  codex: { name: 'Codex', img: 'img/agent_codex.png', bin: 'codex' },
};
const ORDER = ['opencode', 'claude', 'codex'];
const MODELS = {
  claude: ['Opus 5.5', 'Sonnet 5.5', 'Haiku 5.5'],
  codex: ['GPT-6-Luna'],
  opencode: ['Big Pickle', 'Claude Sonnet 5.5', 'GPT-6-Luna'],
};
const EFFORTS = ['low', 'medium', 'high'];
const PALETTE = ['#00897B', '#5E7CE2', '#C2185B', '#7CB342', '#EF6C00', '#8E24AA', '#0288D1', '#6D4C41'];
const SLASH = {
  claude: ['/model', '/effort', '/resume', '/mcp', '/compact', '/clear', '/login', '/help'],
  codex: ['/model', '/resume', '/mcp', '/compact', '/new', '/init', '/status'],
  opencode: ['/models', '/sessions', '/new', '/compact', '/help'],
};

const icon = (name, cls = '') => (ICONS[name] || '').replace('<svg', `<svg class="${cls}"`);
const esc = (s) => String(s).replace(/[&<>"]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]));
const fmt = (s, ...a) => s.replace(/\{(\d)\}/g, (_, i) => a[i]);

export function createDemo({ device, screen, lang, onScreen, onLang }) {
  let L = lang;
  const T = () => STRINGS[L].app;
  const tr = (en, ru) => (L === 'ru' ? ru : en);
  const size = (mb) => (mb >= 1000 ? `${(mb / 1000).toFixed(1).replace('.', L === 'ru' ? ',' : '.')} ${tr('GB', 'ГБ')}` : mb < 1 ? `${Math.round(mb * 1000)} ${tr('kB', 'кБ')}` : `${mb} ${tr('MB', 'МБ')}`);
  const when = () => tr('19 Dec, 18:39', '19 дек., 18:39');

  const s = {
    kind: device,
    screen: 'home',
    running: 'claude',
    status: 'running',
    agent: 'claude',
    easy: true,
    programs: [],
    speech: { gigaam: 'ready', whisper: 'none', progress: 0, chosen: 'gigaam' },
    overlay: null,
    drawer: false,
    tab: 'chats',
    folder: 'montage',
    open: { montage: true, 'coffee-site': true, pomodoro: true },
    folders: ['montage', 'coffee-site', 'pomodoro'],
    chat: null,
    model: { claude: 'Sonnet 5.5', codex: 'GPT-6-Luna', opencode: 'Big Pickle' },
    effort: { claude: 'medium', codex: 'medium', opencode: 'medium' },
    term: {},
    busy: false,
    menu: null,
    attachments: [],
    input: '',
    lastPrompt: '',
    rec: null,
    recSec: 0,
    needsRestart: false,
    chats: {
      claude: [
        { id: 'c1', folder: 'montage', kind: 'video', en: 'Cut the pauses and add subtitles', ru: 'Вырезать паузы и добавить субтитры' },
        { id: 'c2', folder: 'coffee-site', kind: 'site', en: 'Landing page for a coffee shop', ru: 'Лендинг для кофейни' },
        { id: 'c3', folder: null, kind: 'free', en: 'How much space is free?', ru: 'Сколько места свободно?' },
      ],
      codex: [{ id: 'x1', folder: 'pomodoro', kind: 'app', en: 'Pomodoro timer', ru: 'Таймер помодоро' }],
      opencode: [{ id: 'o1', folder: null, kind: 'free', en: 'Hello', ru: 'Привет' }],
    },
    mcp: {
      claude: [
        { name: 'context7', target: 'https://mcp.context7.com/mcp', on: true },
        { name: 'playwright', target: 'npx @playwright/mcp@latest', on: true },
      ],
      codex: [{ name: 'context7', target: 'npx -y @upstash/context7-mcp', on: true }],
      opencode: [],
    },
    plugins: {
      claude: [
        { name: 'frontend-design', from: 'claude-plugins-official', on: true },
        { name: 'commit-commands', from: 'claude-plugins-official', on: false },
      ],
      codex: [],
      opencode: [],
    },
    path: '/root/workspace',
    hidden: false,
    x: null,
    xinput: '',
    xhist: [],
    clean: null,
    upd: null,
    toast: null,
  };

  let timers = [];
  let busyTick = null;
  let toastTimer = null;
  const later = (ms, fn) => { const id = setTimeout(fn, ms); timers.push(id); return id; };
  const stopTimers = () => { timers.forEach(clearTimeout); timers = []; clearInterval(busyTick); busyTick = null; };

  // ---------- small parts ----------
  const now = () => new Date().toTimeString().slice(0, 5);
  const sysbar = () => `<div class="sysbar"><span>${now()}</span><span class="r"><svg viewBox="0 0 24 24" style="width:16px;height:16px"><path d="M2 20h3v-3H2zm5 0h3v-7H7zm5 0h3V9h-3zm5 0h3V4h-3z" fill="currentColor"/></svg><span class="batt"></span></span></div>`;
  const navbar = () => `<div class="navbar">
      <button data-act="back" aria-label="Back"><svg viewBox="0 0 24 24"><path d="M17 4 7 12l10 8z" fill="none" stroke="currentColor" stroke-width="2" stroke-linejoin="round"/></svg></button>
      <button data-act="home" aria-label="Home"><svg viewBox="0 0 24 24"><circle cx="12" cy="12" r="7.5" fill="none" stroke="currentColor" stroke-width="2"/></svg></button>
      <button data-act="recents" aria-label="Recent apps"><svg viewBox="0 0 24 24"><rect x="5" y="5" width="14" height="14" rx="2.5" fill="none" stroke="currentColor" stroke-width="2"/></svg></button>
    </div>`;
  const sw = (on, act, arg = '') => `<button class="sw ${on ? 'on' : ''}" data-act="${act}" data-arg="${arg}" role="switch" aria-checked="${on}"></button>`;
  const memUsed = () => Math.round(((s.running ? 3.4 : 2.6) + (s.programs.length ? 0.1 : 0)) * 10) / 10;
  const meter = () => {
    const used = memUsed();
    const filled = Math.round((used / 7.4) * 10);
    const segs = Array.from({ length: 10 }, (_, i) => `<i class="${i < filled ? 'f' : ''}"></i>`).join('');
    return `<button class="meter" data-act="memory"><span>${fmt(T().memShort, String(used).replace('.', L === 'ru' ? ',' : '.'))}</span><span class="segs">${segs}</span></button>`;
  };
  const back = (title, extra = '') => `<div class="bar"><button class="ibtn" data-act="back" aria-label="Back">${icon('back')}</button><div class="title">${title}</div>${extra}</div>`;

  // ---------- home ----------
  function home() {
    const a = s.running && AGENTS[s.running];
    const strip = a ? `<div class="running"><img src="${a.img}" alt=""><span class="name">${a.name}</span>
        <span class="dot ${s.status === 'starting' ? 'starting' : ''}">${s.status === 'starting' ? T().starting : T().running}</span>
        <span style="flex:1"></span><button class="tbtn" data-act="stopAgent">${T().stop}</button></div>` : '';
    const tiles = [];
    for (const id of ORDER) {
      const ag = AGENTS[id];
      const badge = s.running === id ? '<span class="badge run"></span>' : '';
      tiles.push(`<button class="tile" data-act="openAgent" data-arg="${id}"><span class="ic"><img src="${ag.img}" alt=""></span>${badge}<span class="label">${ag.name}</span></button>`);
    }
    for (const m of ['gigaam', 'whisper']) {
      const st = s.speech[m];
      const badge = s.speech.chosen === m ? `<span class="badge ok">${icon('check')}</span>` : st === 'none' ? `<span class="badge dl">${icon('download')}</span>` : '';
      const ring = st === 'loading' ? `<span class="ring" style="clip-path: inset(0 ${100 - s.speech.progress}% 0 0)"></span>` : '';
      tiles.push(`<button class="tile" data-act="speech" data-arg="${m}"><span class="ic">${icon('model_' + m, 'full')}</span>${ring}${badge}<span class="label">${m === 'gigaam' ? 'GigaAM' : 'Whisper'}</span></button>`);
    }
    const tool = (act, ic, color, label) => `<button class="tile" data-act="${act}"><span class="ic" style="background:${color}">${icon(ic)}</span><span class="label">${label}</span></button>`;
    tiles.push(tool('files', 'folder', '#3D7BD9', T().files));
    tiles.push(tool('terminal', 'terminal', '#2B2F36', T().terminal));
    tiles.push(tool('cleanup', 'cleanup', '#D9822B', T().cleanup));
    tiles.push(tool('updates', 'update', '#6B5BD2', T().updates));
    s.programs.forEach((p, i) => {
      tiles.push(`<button class="tile" data-act="program" data-arg="${p}"><span class="ic letters" style="background:${PALETTE[(i + 3) % PALETTE.length]}">${p.slice(0, 1).toUpperCase()}${p.split('-')[1]?.[0] || ''}</span><span class="label">${p}</span></button>`);
    });
    return `${'<div class="bar"><img class="logo" src="img/logo.png" alt=""><div class="title">ReAnyPhone</div>'}
      ${meter()}${s.kind === 'tablet' ? `<button class="tbtn" data-act="memory">${T().optimize}</button>` : ''}
      <button class="ibtn" data-act="settings" aria-label="${T().settings}">${icon('settings')}</button></div>
      ${strip}
      <div class="home-scroll"><div class="grid">${tiles.join('')}</div></div>
      <div class="easybar"><div style="flex:1"><div class="t">${T().easyTitle}</div><div class="s">${T().easyText}</div></div>${sw(s.easy, 'easy')}</div>`;
  }

  function starting() {
    const a = AGENTS[s.agent];
    return `<div class="starting-page"><img src="${a.img}" alt=""><div class="spin"></div>
      <div class="big">${fmt(T().startingAgent, a.name)}</div><div class="muted">${T().startingUsual}</div></div>`;
  }

  // ---------- agent terminal ----------
  const folderName = () => s.folder || '';
  const cwd = () => `~/workspace${s.folder ? '/' + s.folder : ''}`;
  function banner(id) {
    if (id === 'claude') {
      return [
        `<span class="boxl"><span class="o">✻</span> <b>Claude Code</b>\n\n  <span class="dim">${cwd()}</span></span>`,
        '',
        `<span class="dim">  ${tr('/ for commands · esc to interrupt · ↑ for history', '/ — команды · esc — прервать · ↑ — история')}</span>`,
        '',
      ];
    }
    if (id === 'codex') {
      return [
        `<span class="c">&gt;_</span> <b>OpenAI Codex</b> <span class="dim">(v0.179.0)</span>`,
        `   <span class="dim">${cwd()}</span>`,
        `<span class="dim">permissions:</span> <span class="p b">YOLO mode</span>`,
        '',
        `<span class="dim">To get started, describe a task or try one of these commands:</span>`,
        '',
        `<b>/init</b> <span class="dim">- create an AGENTS.md file with instructions for Codex</span>`,
        `<b>/status</b> <span class="dim">- show current session configuration</span>`,
        `<b>/model</b> <span class="dim">- choose what model and reasoning effort to use</span>`,
        '',
      ];
    }
    return [
      '',
      `<span class="b">  ▄▀▀▀ ▄▀▀▄ ▄▀▀▀ ▄▀▀▄   <span class="dim">▄▀▀▀ ▄▀▀▄ █▀▀▄ ▄▀▀▀</span></span>`,
      `<span class="b">  █  █ █▀▀  █▀▀  █  █   <span class="dim">█    █  █ █  █ █▀▀ </span></span>`,
      `<span class="b">  ▀▀▀  ▀    ▀▀▀▀ ▀  ▀   <span class="dim">▀▀▀▀  ▀▀  ▀▀▀  ▀▀▀▀</span></span>`,
      '',
      `<span class="dim">  2.6.4 · ${cwd()}</span>`,
      '',
    ];
  }
  const lines = () => (s.term[s.agent] ||= banner(s.agent));
  const bullet = () => ({ claude: '<span class="g">⏺</span>', codex: '<span class="g">•</span>', opencode: '<span class="c">┃</span>' }[s.agent]);
  const sayLine = (text) => (s.agent === 'claude' ? `<b>⏺</b> ${text}` : s.agent === 'codex' ? `<span class="dim">•</span> ${text}` : `  ${text}`);
  function toolLine(kind, arg, out) {
    const a = s.agent;
    let head;
    if (a === 'claude') head = `${bullet()} <b>${kind}</b>(${esc(arg)})`;
    else if (a === 'codex') head = `${bullet()} <b>${kind === 'Bash' ? 'Ran' : 'Edited'}</b> ${esc(arg)}`;
    else head = `${bullet()} <span class="dim">${kind}</span> ${esc(arg)}`;
    if (!out) return head;
    const pre = a === 'claude' ? '  ⎿  ' : a === 'codex' ? '  └ ' : '    ';
    return `${head}\n<span class="dim">${pre}${out}</span>`;
  }
  const userLine = (text) => `<span class="u">&gt; ${esc(text)}</span>`;
  const statusLine = () => {
    const a = s.agent;
    if (a === 'claude') return `<span class="dim">  ${s.model.claude} · ${s.effort.claude} effort · ${cwd()}</span>`;
    if (a === 'codex') return `<span class="g">${s.model.codex} ${s.effort.codex}</span> <span class="dim">·</span> <span class="g">${cwd()}</span>`;
    return `<span class="c">Build</span> <span class="dim">· ${s.model.opencode}${s.model.opencode === 'Big Pickle' ? ' (free)' : ''}</span>`;
  };

  function termHtml() {
    const out = lines().map((l) => `<div class="l">${l}</div>`);
    if (s.busy) out.push(`<div class="l"><span class="o" id="busy">${busyText()}</span></div>`);
    if (s.menu) {
      const m = s.menu;
      out.push(`<div class="l menu agentline"><b>${m.title}</b>\n${m.items.map((it, i) => `<span class="${i === m.idx ? 'sel' : ''}">${i === m.idx ? '›' : ' '} ${i + 1}. ${it}${it === m.cur ? ' <span class="g">✓</span>' : ''}</span>`).join('\n')}\n<span class="dim">${tr('↑↓ to move · enter to pick · esc to go back', '↑↓ — выбор · enter — выбрать · esc — назад')}</span></div>`);
    } else {
      const typed = s.input.startsWith('/') ? esc(s.input) : '';
      const ph = typed ? '' : `<span class="dim">${s.agent === 'codex' ? 'Ask Codex to do anything' : s.agent === 'opencode' ? 'Ask anything…' : ''}</span>`;
      out.push(`<div class="l agentline">${s.agent === 'codex' ? '›' : '&gt;'} ${typed}<span class="cursor">&nbsp;</span>${ph}</div>`);
      if (typed) {
        const list = SLASH[s.agent].filter((c) => c.startsWith(s.input.split(' ')[0]));
        out.push(`<div class="l dim">${list.map((c, i) => (i === 0 ? `<span class="o">${c}</span>` : c)).join('\n') || tr('no such command', 'нет такой команды')}</div>`);
      }
      out.push(`<div class="l">${statusLine()}</div>`);
    }
    return out.join('');
  }
  function busyText() {
    const sec = Math.max(1, Math.round((Date.now() - s.busy) / 1000));
    if (s.agent === 'claude') return `✻ ${tr('Working', 'Работаю')}… (${sec}s · esc to interrupt)`;
    if (s.agent === 'codex') return `• Working (${sec}s • esc to interrupt)`;
    return `■■□□ working · ${sec}s`;
  }
  function paintTerm() {
    const el = screen.querySelector('#term');
    if (!el) return;
    el.innerHTML = termHtml();
    el.scrollTop = el.scrollHeight;
  }

  function sidebar() {
    const a = AGENTS[s.agent];
    let body = '';
    if (s.tab === 'chats') {
      const mine = s.chats[s.agent];
      body += `<button class="newchat" data-act="newChat">${icon('add')}${T().newChat}<span class="muted">· ${s.folder || T().workspace}</span></button>`;
      body += `<div class="sec">${icon('folder')}${T().folders}</div>`;
      for (const f of s.folders) {
        const list = mine.filter((c) => c.folder === f);
        body += `<button class="folder ${s.folder === f ? 'cur' : ''}" data-act="folder" data-arg="${f}">${icon('folder')}${esc(f)}<span class="n">${list.length}</span></button>`;
        if (s.open[f]) body += list.map((c) => `<button class="chat ${s.chat === c.id ? 'cur' : ''}" data-act="openChat" data-arg="${c.id}">${esc(c[L])}<span class="when">${when()}</span></button>`).join('');
      }
      body += `<div class="sec">${icon('chat')}${T().loose}</div>`;
      const loose = mine.filter((c) => !c.folder);
      body += loose.length ? loose.map((c) => `<button class="chat ${s.chat === c.id ? 'cur' : ''}" style="padding-left:12px" data-act="openChat" data-arg="${c.id}">${esc(c[L])}<span class="when">${when()}</span></button>`).join('') : `<div class="empty">${T().noChats}</div>`;
    } else {
      const isMcp = s.tab === 'mcp';
      const list = (isMcp ? s.mcp : s.plugins)[s.agent];
      body += `<div class="sec" style="padding-top:4px">${fmt(isMcp ? T().mcpOf : T().pluginsOf, a.name)}</div>`;
      if (s.needsRestart) body += `<div class="apply">${fmt(T().applyNote, a.name)}<br><button class="tbtn" data-act="restart">${T().applyBtn}</button></div>`;
      if (!list.length) body += `<div class="empty">${fmt(isMcp ? T().mcpNone : T().pluginsNone, a.name)}</div>`;
      list.forEach((t, i) => {
        const canSwitch = !(isMcp && s.agent === 'opencode');
        const st = isMcp ? `<div class="st ${t.on ? 'ok' : 'off'}">${t.on ? T().connected : T().off}</div>` : '';
        body += `<div class="tool"><div class="info"><div class="nm">${esc(t.name)}</div><div class="tg">${esc(isMcp ? t.target : t.from)}</div>${st}</div>
          ${canSwitch ? sw(t.on, 'toggleTool', i) : ''}<button class="ibtn" data-act="removeTool" data-arg="${i}" aria-label="${T().remove}">${icon('delete')}</button></div>`;
      });
      body += `<div class="side-actions"><button class="obtn" data-act="addTool">${icon('add')}${T().add}</button></div>`;
      if (isMcp && s.agent === 'claude') body += `<div class="manage">${T().connectorsNote}</div>`;
      if (isMcp && s.agent === 'opencode') body += `<div class="manage">${T().opencodeNoSwitch}</div>`;
    }
    const tabs = ['chats', 'plugins', 'mcp'].map((t) => `<button class="${s.tab === t ? 'on' : ''}" data-act="tab" data-arg="${t}">${T()[t]}</button>`).join('');
    return `<aside class="side ${s.drawer ? 'open' : ''}">
      <div class="side-head"><span class="t">${T().sidebar}</span>
        <button class="ibtn" data-act="refresh" aria-label="${T().refresh}">${icon('refresh')}</button>
        <button class="ibtn" data-act="addFolder" aria-label="${T().newFolder}">${icon('add_folder')}</button></div>
      <div class="side-body">${body}</div>
      <div class="side-tabs">${tabs}</div></aside>`;
  }

  function shell() {
    const a = AGENTS[s.agent];
    const phone = s.kind === 'phone';
    const chip = (act, ic, label) => `<button class="chip" data-act="${act}" aria-label="${label}">${icon(ic)}<span>${label}</span></button>`;
    const pick = `<button class="agentpick" data-act="agentMenu"><img src="${a.img}" alt="">${phone ? '' : `<span class="nm">${a.name}<span class="fd">${folderName() || T().workspace}</span></span>`}${icon('expand')}</button>`;
    const head = `<div class="shead">${phone ? `<button class="ibtn" data-act="drawer" aria-label="${T().sidebar}">${icon('menu')}</button>` : ''}${pick}
      <div class="chips">${chip('model', 'model', T().model)}${chip('effort', 'effort', phone ? T().effort : fmt(T().effortLevel, s.effort[s.agent]))}${chip('attach', 'attach', T().files)}${chip('connectors', 'plug', T().connectors)}
      <button class="ibtn" data-act="more" aria-label="${T().more}">${icon('more')}</button></div></div>`;
    if (!s.easy) {
      return `<div class="shell"><div class="main"><div class="term" id="term">${termHtml()}</div><div class="plain-note">${T().controlsOff}</div></div></div>`;
    }
    const files = s.attachments.length ? `<div class="files-row">${s.attachments.map((f, i) => `<span class="file-chip">${icon(f.endsWith('.mp4') ? 'movie' : f.endsWith('.jpg') ? 'image' : 'music')}${esc(f)}<button class="x" data-act="unattach" data-arg="${i}" aria-label="Remove">${icon('close')}</button></span>`).join('')}</div>` : '';
    const field = s.rec
      ? `<div class="field rec"><span class="rdot"></span><span>${s.rec === 'busy' ? T().recognizing : fmt(T().listening, '0:0' + s.recSec)}</span><span class="wave">${s.rec === 'rec' ? Array.from({ length: 14 }, (_, i) => `<i style="animation-delay:${(i * 0.07).toFixed(2)}s"></i>`).join('') : ''}</span></div>`
      : `<div class="field"><input data-input="shell" value="${esc(s.input)}" placeholder="${T().inputHint}" autocomplete="off" enterkeyhint="send"></div>`;
    const main = `<div class="main">${head}<div class="term" id="term">${termHtml()}</div>${files}
      <div class="keys"><button class="key esc" data-act="key" data-arg="esc">Esc</button><button class="key" data-act="key" data-arg="slash">${icon('slash')}</button>
        <button class="key" data-act="key" data-arg="up">${icon('arrow_up')}</button><button class="key" data-act="key" data-arg="down">${icon('arrow_down')}</button>
        <button class="key paste" data-act="key" data-arg="paste">${icon('paste')}${phone ? '' : T().paste}</button></div>
      <div class="composer">${field}<button class="mic ${s.rec ? 'rec' : ''}" data-act="mic" aria-label="Mic">${icon(s.rec ? 'check' : 'mic')}</button>
        <button class="send ${s.busy ? 'stop' : ''}" data-act="send" aria-label="${s.busy ? T().stop : 'Send'}">${icon(s.busy ? 'stop' : 'send')}</button></div></div>`;
    return `<div class="shell">${sidebar()}${phone && s.drawer ? '<div class="scrim" data-act="drawer"></div>' : ''}${main}</div>`;
  }

  // ---------- files ----------
  const FS = {
    '/root': [['workspace', 'd'], ['.cache', 'd', 1], ['.claude', 'd', 1], ['.codex', 'd', 1], ['.config', 'd', 1]],
    '/root/workspace': [['attachments', 'd'], ['coffee-site', 'd'], ['montage', 'd'], ['pomodoro', 'd'], ['AGENTS.md', 0.0027]],
    '/root/workspace/attachments': [['photo.jpg', 3.1], ['video.mp4', 182]],
    '/root/workspace/montage': [['cut.mp4', 41], ['final.mp4', 38], ['subs.ass', 0.012], ['words.json', 0.046]],
    '/root/workspace/coffee-site': [['hero.jpg', 0.31], ['index.html', 0.006], ['style.css', 0.004]],
    '/root/workspace/pomodoro': [['app.js', 0.005], ['index.html', 0.009], ['manifest.json', 0.001]],
  };
  function files() {
    const items = (FS[s.path] || []).filter((f) => s.hidden || !f[2]);
    const rows = items.map(([n, t]) => `<div class="row" data-act="fileOpen" data-arg="${n}"><span class="ico ${t === 'd' ? '' : 'file'}">${icon(t === 'd' ? 'folder' : 'file')}</span>
        <div class="grow"><div class="nm">${esc(n)}</div><div class="meta">${t === 'd' ? '' : size(t) + ' · '}${when()}</div></div>
        <button class="ibtn" data-act="fileMenu" data-arg="${n}" aria-label="${T().more}">${icon('more')}</button></div>`).join('');
    const extra = `<button class="ibtn" data-act="toast" data-arg="demoFilesStay" aria-label="${T().importFiles}">${icon('import')}</button>
      <button class="ibtn" data-act="toast" data-arg="demoFilesStay" aria-label="${T().newFolder}">${icon('add_folder')}</button>
      <button class="ibtn ${s.hidden ? 'on' : ''}" data-act="hidden" aria-label="${T().showHidden}">${icon('visibility')}</button>`;
    const up = s.path !== '/root' ? `<button class="ibtn" data-act="up" aria-label="Up">${icon('up')}</button>` : '';
    return `${back(T().files, extra)}<div class="page"><div class="page-inner"><div class="pathbar">${up}<span>${s.path}</span></div>${rows || `<div class="center-msg">${T().filesEmpty}</div>`}</div></div>`;
  }

  // ---------- Linux terminal ----------
  const prompt = () => `<span class="g">root@localhost</span>:<span class="c">~</span># `;
  function xterm() {
    if (!s.x) s.x = [`<span class="dim">${T().termHello}</span>`, ''];
    const keys = ['Esc', 'Tab', 'Ctrl', '↑', '↓', '←', '→', '-', '/', '|'];
    return `${back(T().terminal)}<div class="xterm" id="xterm" data-act="xfocus">${s.x.map((l) => `<div>${l}</div>`).join('')}<div>${prompt()}<input class="inl" data-input="xterm" value="${esc(s.xinput)}" autocomplete="off" autocapitalize="off" spellcheck="false" enterkeyhint="go"></div></div>
      <div class="xbar">${keys.map((k) => `<button class="key" data-act="xkey" data-arg="${k}">${k}</button>`).join('')}<button class="key" data-act="toast" data-arg="notInDemo">${icon('mic')}</button></div>`;
  }
  function runX(cmd) {
    cmd = cmd.trim();
    s.x.push(prompt() + esc(cmd));
    if (cmd) s.xhist.push(cmd);
    const out = (t) => s.x.push(t);
    const c = cmd.replace(/\s+/g, ' ');
    if (!c) { /* empty line */ } else if (c === 'clear') { s.x = []; } else if (c === 'help') { out(T().termHelp); } else if (c === 'ls') { out('<span class="c">workspace</span>'); } else if (c === 'pwd') { out('/root'); } else if (c === 'whoami') { out('root'); } else if (c === 'node -v' || c === 'node --version') { out('v24.24.0'); } else if (/^python3? (-V|--version)$/.test(c)) { out('Python 3.13.5'); } else if (c.startsWith('ffmpeg')) {
      out('ffmpeg version 7.1.2-0+deb13u1 Copyright (c) 2000-2025 the FFmpeg developers\nbuilt with gcc 14 (Debian 14.2.0-19)\nlibavutil      59. 39.100 / 59. 39.100\nlibavcodec     61. 19.101 / 61. 19.101');
    } else if (c === 'uname -a') { out('Linux localhost 5.4.254-qgki-ga1b2 #1 SMP PREEMPT aarch64 GNU/Linux'); } else if (/^echo /.test(c)) { out(esc(cmd.slice(5))); } else if (c === 'exit') { go('home'); return; } else if (/^npm (i|install) (-g|--global) http-server$/.test(c)) {
      if (s.programs.includes('http-server')) { out('\nup to date in 1s'); } else {
        s.xbusy = true;
        later(700, () => { s.x.push('<span class="dim">⠙ reify:http-server: timing reifyNode:node_modules/http-server</span>'); repaintX(); });
        later(1900, () => { s.x.pop(); s.x.push('\nadded 48 packages in 5s', '', `<span class="o">${fmt(T().newIcon, 'http-server')}</span>`); s.programs.push('http-server'); s.xbusy = false; repaintX(true); });
      }
    } else if (c.startsWith('http-server')) {
      out('Starting up http-server, serving <span class="c">./</span>\n\nAvailable on:\n  <span class="g">http://127.0.0.1:8080</span>\nHit CTRL-C to stop the server');
    } else { out(esc(fmt(T().termUnknown, c.split(' ')[0]))); }
    repaintX(true);
  }
  function repaintX(focus) {
    if (s.screen !== 'terminal') return;
    render();
    const el = screen.querySelector('#xterm');
    if (el) el.scrollTop = el.scrollHeight;
    if (focus) focusInput('xterm');
  }

  // ---------- settings, updates, cleanup ----------
  function settings() {
    const langBtn = (v, label) => `<button class="${(s.langPick || 'system') === v ? 'on' : ''}" data-act="lang" data-arg="${v}">${(s.langPick || 'system') === v ? icon('check') : ''}${label}</button>`;
    const set = (key, title, text) => `<div class="setting" data-act="setting" data-arg="${key}"><div class="grow"><div class="t">${title}</div><div class="s">${text}</div></div>${sw(s[key] ?? (key !== 'phoneFiles'), 'setting', key)}</div>`;
    const done = (t, d) => `<div class="check-item"><div class="t">✓ ${t}</div><div class="s">${d}</div></div>`;
    return `${back(T().settingsTitle)}<div class="page"><div class="page-inner">
      <div class="h-orange">${T().language}</div>
      <div class="seg">${langBtn('system', T().langSystem)}${langBtn('en', 'English')}${langBtn('ru', 'Русский')}</div>
      <div class="hr"></div><div class="h-orange">${T().agents}</div>
      ${set('phoneFiles', T().phoneFiles, T().phoneFilesText)}${set('startOnOpen', T().startOnOpen, T().startOnOpenText)}${set('lightPage', T().lightPage, T().lightPageText)}
      <div class="hr"></div><div class="h-orange">${T().bgTitle}</div><div class="setting" style="cursor:default"><div class="s">${T().bgText}</div></div>
      ${done(T().bgBattery, T().bgBatteryDone)}${done(T().bgAutostart, T().bgAutostartDone)}${done(T().bgChildren, T().bgChildrenDone)}
      <div class="hr"></div><div class="h-orange">${T().about}</div>
      <div class="setting" style="cursor:default"><div class="s">${T().version}</div></div>
      <a class="tbtn" style="display:inline-block;text-decoration:none" href="https://github.com/Deskezz-exe/ReAnyPhone" target="_blank" rel="noopener">${T().sourceLink}</a>
      </div></div>`;
  }
  function updates() {
    if (!s.upd) { s.upd = 'checking'; later(1100, () => { s.upd = 'done'; if (s.screen === 'updates') render(); }); }
    const ag = ORDER.map((id) => `<div class="row" style="cursor:default"><span class="ico"><img src="${AGENTS[id].img}" alt="" style="width:36px;height:36px;border-radius:9px"></span><div class="grow"><div class="nm">${AGENTS[id].name}</div><div class="meta">${T().upToDate}</div></div></div>`).join('');
    return `${back(T().updates)}<div class="page"><div class="page-inner">
      <div class="h-orange">ReAnyPhone</div><div>${fmt(T().installed, '1.0.0')}</div>
      ${s.upd === 'checking' ? `<div class="center-msg"><div class="spin"></div>${T().checking}</div>` : `<div class="check-item"><div class="t">✓ ${T().latest}</div></div>`}
      <div class="hr"></div><div class="h-orange">${T().agentVersions}</div>${ag}</div></div>`;
  }
  function cleanup() {
    if (!s.clean) {
      s.clean = { state: 'scan', items: [{ k: 'caches', mb: 612, on: true }, { k: 'temporary', mb: 38, on: true }, { k: 'big1', mb: 182, on: false, name: 'attachments/video.mp4' }, { k: 'big2', mb: 41, on: false, name: 'montage/cut.mp4' }] };
      later(1200, () => { s.clean.state = 'list'; if (s.screen === 'cleanup') render(); });
    }
    const c = s.clean;
    let body;
    if (c.state === 'scan') body = `<div class="center-msg"><div class="spin"></div>${T().scanning}</div>`;
    else if (c.state === 'done') body = `<div class="center-msg"><div class="check-item"><div class="t">✓ ${fmt(T().freed, size(c.freed))}</div></div>${T().nothing}</div>`;
    else {
      const item = (it, title, text) => `<div class="setting" data-act="cleanPick" data-arg="${it.k}"><span class="cbox ${it.on ? 'on' : ''}">${it.on ? icon('check') : ''}</span><div class="grow"><div class="t">${title}</div>${text ? `<div class="s">${text}</div>` : ''}</div><span class="size">${size(it.mb)}</span></div>`;
      const [a, b, x, y] = c.items;
      const total = c.items.filter((i) => i.on).reduce((n, i) => n + i.mb, 0);
      body = `<p class="setting s" style="color:var(--a-muted)">${T().cleanupIntro}</p>${item(a, T().caches, T().cachesText)}${item(b, T().temporary, T().temporaryText)}
        <div class="hr"></div><div class="h-orange">${T().bigFiles}</div><div class="s" style="color:var(--a-muted);font-size:12.5px">${T().bigFilesText}</div>${item(x, x.name)}${item(y, y.name)}
        <button class="big-btn" data-act="cleanGo" ${total ? '' : 'disabled'}>${fmt(T().deleteBtn, size(total))}</button>`;
    }
    return `${back(T().cleanup)}<div class="page"><div class="page-inner">${body}</div></div>`;
  }

  // ---------- overlays ----------
  const dialog = (title, text, acts, extra = '') => `<div class="overlay" data-act="closeOverlay"><div class="dialog" data-stop><h4>${title}</h4>${text ? `<p>${text}</p>` : ''}${extra}<div class="acts">${acts}</div></div></div>`;
  const sheet = (inner) => `<div class="overlay bottom" data-act="closeOverlay"><div class="sheet" data-stop><div class="grab"></div>${inner}</div></div>`;
  function overlayHtml() {
    const o = s.overlay;
    if (!o) return '';
    if (o.type === 'menu') {
      return `<div class="overlay" style="background:transparent" data-act="closeOverlay"><div class="popmenu" data-stop style="${o.pos}">${o.items().map((it) => `<button data-act="${it.act}" data-arg="${it.arg ?? ''}" class="${it.cur ? 'cur' : ''}">${it.img ? `<img src="${it.img}" alt="">` : it.icon ? icon(it.icon) : ''}<span>${it.label}${it.sub ? `<span class="sub">${it.sub}</span>` : ''}</span></button>`).join('')}</div></div>`;
    }
    return o.html();
  }
  function openMenu(el, items) {
    const sr = screen.getBoundingClientRect();
    const k = sr.width / screen.offsetWidth;
    const r = el.getBoundingClientRect();
    const top = (r.bottom - sr.top) / k + 4;
    const right = (sr.right - r.right) / k;
    const left = (r.left - sr.left) / k;
    const pos = left < screen.offsetWidth / 2 ? `top:${top}px;left:${Math.max(8, left)}px` : `top:${top}px;right:${Math.max(8, right)}px`;
    s.overlay = { type: 'menu', pos, items };
    render();
  }
  function toast(text) {
    s.toast = text;
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => { s.toast = null; render(); }, 2200);
    render();
  }

  // ---------- agent actions ----------
  function startAgent(id) {
    stopWork();
    s.agent = id;
    s.running = id;
    s.status = 'starting';
    s.chat = null;
    s.needsRestart = false;
    s.term[id] = banner(id);
    go('starting');
    later(1500, () => { s.status = 'running'; if (s.screen === 'starting') go('shell'); else render(); });
  }
  function openAgent(id) {
    if (s.running === id && s.status === 'running') { s.agent = id; go('shell'); return; }
    if (s.running && s.running !== id) {
      const a = AGENTS[id];
      const b = AGENTS[s.running];
      s.overlay = { html: () => dialog(fmt(T().switchTitle, a.name), fmt(T().switchText, a.name, b.name), `<button class="tbtn" data-act="closeOverlay">${T().cancel}</button><button class="tbtn" data-act="doSwitch" data-arg="${id}">${T().switchBtn}</button>`) };
      render();
      return;
    }
    startAgent(id);
  }
  function stopWork() {
    stopTimers();
    s.busy = false;
    s.menu = null;
    s.rec = null;
  }
  function interrupt() {
    stopTimers();
    s.busy = false;
    lines().push(s.agent === 'claude' ? '<span class="r">  ⎿  Interrupted by user</span>' : '<span class="r">■ Conversation interrupted</span>', '');
    render();
  }
  function scriptFor(kind, prompt) {
    const file = s.attachments.find((f) => f.endsWith('.mp4')) || 'video.mp4';
    const photo = s.attachments.find((f) => f.endsWith('.jpg')) || 'photo.jpg';
    if (kind === 'video') {
      return [
        [600, sayLine(tr("I'll find the pauses using word times from the speech model, cut them out and burn in subtitles.", 'Найду паузы по времени слов из модели речи, вырежу их и вшиву субтитры.'))],
        [900, toolLine('Bash', `gigaam --words ${file} > words.json`, tr('214 words · 1:42', '214 слов · 1:42'))],
        [1100, toolLine('Bash', 'python3 find_pauses.py words.json --min 0.4', tr('17 pauses, 23.6 s in total', '17 пауз, всего 23,6 с'))],
        [1400, toolLine('Bash', `ffmpeg -i ${file} -filter_complex "select=…,concat=n=18" cut.mp4`, 'cut.mp4 · 1:18')],
        [900, toolLine('Write', 'make_subs.py', tr('Wrote 64 lines', 'Записано 64 строки'))],
        [900, toolLine('Bash', 'python3 make_subs.py words.json --style bold > subs.ass', 'subs.ass · 46 events')],
        [1500, toolLine('Bash', 'ffmpeg -i cut.mp4 -vf ass=subs.ass -c:a copy final.mp4', 'final.mp4 · 1:18 · 1080×1920 · 38 MB')],
        [700, sayLine(tr('Done: removed 17 pauses (−23.6 s) and added word-by-word subtitles. The result is <span class="c">montage/final.mp4</span>.', 'Готово: вырезал 17 пауз (−23,6 с) и добавил субтитры по словам. Результат — <span class="c">montage/final.mp4</span>.'))],
      ];
    }
    if (kind === 'site') {
      return [
        [600, sayLine(tr('One page: a hero photo, the menu, opening hours and a map link. No frameworks, so it opens anywhere.', 'Одна страница: фото, меню, часы работы и ссылка на карту. Без фреймворков, чтобы открывалась где угодно.'))],
        [800, toolLine('Bash', 'mkdir -p coffee-site')],
        [1200, toolLine('Write', 'coffee-site/index.html', tr('Wrote 128 lines', 'Записано 128 строк'))],
        [1000, toolLine('Write', 'coffee-site/style.css', tr('Wrote 96 lines', 'Записано 96 строк'))],
        [1100, toolLine('Bash', `magick ${photo} -resize 1600x -quality 82 coffee-site/hero.jpg`, 'hero.jpg · 310 kB')],
        [900, toolLine('Bash', 'npx http-server coffee-site -p 8080 &', 'Available on: http://127.0.0.1:8080')],
        [700, sayLine(tr('Ready: <span class="c">coffee-site/index.html</span>. It is running at <span class="c">http://127.0.0.1:8080</span>, open it in the phone\'s browser.', 'Готово: <span class="c">coffee-site/index.html</span>. Сайт запущен на <span class="c">http://127.0.0.1:8080</span>, откройте его в браузере телефона.'))],
      ];
    }
    if (kind === 'app') {
      return [
        [600, sayLine(tr('A pomodoro timer in one folder: 25/5 minutes, a ring, a sound and a counter. Works offline and installs to the home screen.', 'Таймер помодоро в одной папке: 25/5 минут, кольцо, звук и счётчик. Работает без интернета и ставится на главный экран.'))],
        [1100, toolLine('Write', 'pomodoro/index.html', tr('Wrote 210 lines', 'Записано 210 строк'))],
        [1000, toolLine('Write', 'pomodoro/app.js', tr('Wrote 140 lines', 'Записано 140 строк'))],
        [700, toolLine('Write', 'pomodoro/manifest.json', tr('Wrote 14 lines', 'Записано 14 строк'))],
        [800, toolLine('Bash', 'node --check pomodoro/app.js', 'OK')],
        [700, sayLine(tr('Done: <span class="c">pomodoro/index.html</span>. Open it in the browser and add it to the home screen to use it like an app.', 'Готово: <span class="c">pomodoro/index.html</span>. Откройте в браузере и добавьте на главный экран — будет как приложение.'))],
      ];
    }
    if (kind === 'free') {
      return [
        [700, toolLine('Bash', 'df -h /data | tail -1', '/dev/block/dm-48  228G  171G   57G  76% /data')],
        [600, sayLine(tr('About 57 GB is free on the phone.', 'На телефоне свободно около 57 ГБ.'))],
      ];
    }
    return [[900, sayLine(fmt(T().demoReply, AGENTS[s.agent].name))]];
  }
  function kindOf(text) {
    const t = text.toLowerCase();
    if (/(video|видео|монтаж|субтитр|subtit|пауз|pause)/.test(t)) return 'video';
    if (/(site|сайт|landing|лендинг|page|страниц)/.test(t)) return 'site';
    if (/(app|прилож|timer|таймер|pomodoro|помодоро)/.test(t)) return 'app';
    if (/(space|место|disk|диск)/.test(t)) return 'free';
    return 'other';
  }
  function runPrompt(text) {
    const kind = kindOf(text);
    const shown = s.attachments.length ? `${text}\n${s.attachments.map((f) => `${s.folder || '.'}/attachments/${f}`).join('\n')}` : text;
    lines().push(userLine(shown), '');
    s.lastPrompt = text;
    s.input = '';
    s.busy = Date.now();
    if (!s.chat) {
      const id = 'n' + Date.now();
      s.chats[s.agent].unshift({ id, folder: s.folder, kind, en: text.slice(0, 40), ru: text.slice(0, 40) });
      s.chat = id;
    }
    const steps = scriptFor(kind, text);
    s.attachments = [];
    render();
    clearInterval(busyTick);
    busyTick = setInterval(() => { const b = screen.querySelector('#busy'); if (b) b.textContent = busyText(); }, 1000);
    let t = 0;
    steps.forEach(([d, html], i) => {
      t += d;
      later(t, () => {
        lines().push(html, '');
        if (i === steps.length - 1) { s.busy = false; clearInterval(busyTick); render(); } else paintTerm();
      });
    });
  }
  function slash(cmd) {
    const c = cmd.trim().split(' ')[0];
    lines().push(`<span class="dim">&gt; ${esc(cmd)}</span>`);
    s.input = '';
    if (c === '/model' || c === '/models') return openModelMenu();
    if (c === '/effort') return openEffortMenu();
    if (c === '/resume' || c === '/sessions') return openResume();
    if (c === '/mcp') {
      const list = s.mcp[s.agent];
      lines().push(list.length ? list.map((m) => `  ${m.on ? '<span class="g">✔</span>' : '<span class="dim">○</span>'} ${esc(m.name)} <span class="dim">${esc(m.target)}</span>`).join('\n') : `  ${fmt(T().mcpNone, AGENTS[s.agent].name)}`, '');
    } else if (c === '/compact') {
      lines().push(`<span class="dim">  ${tr('Conversation compacted (ctrl+o to see the summary)', 'Переписка сжата (ctrl+o — посмотреть пересказ)')}</span>`, '');
    } else if (c === '/clear' || c === '/new') {
      s.term[s.agent] = banner(s.agent);
      s.chat = null;
    } else if (c === '/login') {
      lines().push(`  ${tr('Opening the browser to sign in…', 'Открываю браузер для входа…')}`, `<span class="dim">  ${tr('(in the demo nothing opens)', '(в демо ничего не откроется)')}</span>`, '');
    } else if (c === '/help' || c === '/status' || c === '/init') {
      lines().push(`  ${SLASH[s.agent].join('  ')}`, '');
    } else {
      lines().push(`<span class="r">  ${tr('Unknown command', 'Неизвестная команда')}: ${esc(c)}</span>`, '');
    }
    render();
  }
  function openModelMenu() {
    const items = MODELS[s.agent];
    s.menu = { title: tr('Select a model', 'Выберите модель'), items, idx: Math.max(0, items.indexOf(s.model[s.agent])), cur: s.model[s.agent], pick: (v) => { s.model[s.agent] = v; lines().push(`<span class="dim">  ${tr('Model set to', 'Модель')}: ${v}</span>`, ''); } };
    render();
  }
  function openEffortMenu() {
    s.menu = { title: tr('Effort', 'Усилие'), items: EFFORTS, idx: EFFORTS.indexOf(s.effort[s.agent]), cur: s.effort[s.agent], pick: (v) => { s.effort[s.agent] = v; lines().push(`<span class="dim">  ${tr('Effort set to', 'Усилие')}: ${v}</span>`, ''); } };
    render();
  }
  function openResume() {
    const list = s.chats[s.agent];
    if (!list.length) { lines().push(`<span class="dim">  ${T().noChats}</span>`, ''); render(); return; }
    s.menu = { title: tr('Resume a chat', 'Продолжить чат'), items: list.map((c) => c[L]), idx: 0, pick: (v, i) => openChat(list[i].id) };
    render();
  }
  function openChat(id) {
    const c = s.chats[s.agent].find((x) => x.id === id);
    if (!c) return;
    stopWork();
    s.chat = id;
    s.folder = c.folder;
    s.drawer = false;
    const steps = scriptFor(c.kind, c[L]);
    s.term[s.agent] = [...banner(s.agent), `<span class="dim">  ${fmt(T().resumed, esc(c[L]))}</span>`, '', userLine(c[L]), '', steps[0][1], '', steps[steps.length - 1][1], ''];
    render();
  }
  function newChat() {
    stopWork();
    s.chat = null;
    s.drawer = false;
    s.term[s.agent] = [...banner(s.agent), `<span class="dim">  ${fmt(T().newChatStarted, s.folder || T().workspace)}</span>`, ''];
    render();
  }
  function restartAgent() {
    stopWork();
    s.needsRestart = false;
    const keep = lines().slice();
    s.term[s.agent] = [...keep, `<span class="dim">  — ${tr('restarted with the new settings, the chat continues', 'перезапущен с новыми настройками, чат продолжается')} —</span>`, ''];
    render();
  }
  function startMic() {
    if (s.rec) return;
    s.rec = 'rec';
    s.recSec = 0;
    render();
    const tick = () => later(1000, () => { if (s.rec !== 'rec') return; s.recSec = Math.min(9, s.recSec + 1); render(); tick(); });
    tick();
  }
  function stopMic() {
    s.rec = 'busy';
    render();
    later(800, () => { s.rec = null; s.input = (s.input ? s.input + ' ' : '') + T().voiceText; render(); focusInput('shell'); });
  }
  function send() {
    if (s.busy) { interrupt(); return; }
    if (s.menu) { const m = s.menu; s.menu = null; m.pick(m.items[m.idx], m.idx); render(); return; }
    const text = s.input.trim();
    if (!text) return;
    if (text.startsWith('/')) { slash(text); return; }
    runPrompt(text);
  }
  function key(k) {
    if (k === 'esc') {
      if (s.menu) { s.menu = null; render(); } else if (s.busy) interrupt(); else if (s.input.startsWith('/')) { s.input = ''; render(); }
    } else if (k === 'up' || k === 'down') {
      if (s.menu) { const n = s.menu.items.length; s.menu.idx = (s.menu.idx + (k === 'up' ? n - 1 : 1)) % n; paintTerm(); } else if (k === 'up' && s.lastPrompt) { s.input = s.lastPrompt; render(); }
    } else if (k === 'slash') {
      s.input = s.input.startsWith('/') ? s.input : '/';
      render();
      focusInput('shell');
    } else if (k === 'paste') {
      s.input = (s.input ? s.input + ' ' : '') + T().pasteText;
      toast(T().pasted);
    }
  }

  // ---------- navigation ----------
  function go(screenName) {
    s.screen = screenName;
    s.overlay = null;
    s.drawer = false;
    if (screenName === 'cleanup' && s.clean?.state === 'done') s.clean = null;
    if (screenName === 'updates') s.upd = null;
    render();
    const kind = screenName === 'shell' ? 'shell' : screenName === 'home' ? 'home' : screenName === 'terminal' ? 'terminal' : 'other';
    onScreen?.(kind);
  }
  function goBack() {
    if (s.overlay) { s.overlay = null; render(); return; }
    if (s.drawer) { s.drawer = false; render(); return; }
    if (s.screen === 'files' && s.path !== '/root/workspace' && s.path !== '/root') { s.path = s.path.replace(/\/[^/]+$/, ''); render(); return; }
    if (s.screen !== 'home') go('home');
  }

  const ACTS = {
    back: goBack,
    home: () => go('home'),
    recents: () => toast(T().notInDemo),
    closeOverlay: () => { s.overlay = null; render(); },
    toast: (k) => toast(T()[k]),
    settings: () => go('settings'),
    files: () => { s.path = '/root/workspace'; go('files'); },
    terminal: () => go('terminal'),
    cleanup: () => go('cleanup'),
    updates: () => go('updates'),
    openAgent,
    doSwitch: (id) => { s.overlay = null; startAgent(id); },
    stopAgent: () => { stopWork(); s.running = null; render(); },
    easy: () => { s.easy = !s.easy; render(); },
    program: (p) => { go('terminal'); runX(p); },
    memory: () => {
      const rows = [['ReAnyPhone', T().roleApp, 310, 2]];
      if (s.running) rows.push([AGENTS[s.running].bin, T().roleAgent, 286, 1]);
      if (s.running === 'claude') rows.push(['node playwright-mcp', '', 96, 0]);
      const appMb = rows.reduce((n, r) => n + r[2], 0);
      const used = memUsed();
      s.overlay = { html: () => sheet(`<h4>${T().memTitle}</h4><p>${fmt(T().memUsed, String(used).replace('.', L === 'ru' ? ',' : '.'), String((7.4 - used).toFixed(1)).replace('.', L === 'ru' ? ',' : '.'))}</p>
        <div class="bars"><i style="width:${((used - appMb / 1000) / 7.4) * 100}%;background:#6b625c"></i><i style="width:${(appMb / 1000 / 7.4) * 100}%;background:var(--a-orange)"></i></div>
        <div class="legend"><span><b style="background:#6b625c"></b>Android</span><span><b style="background:var(--a-orange)"></b>ReAnyPhone</span><span><b style="background:var(--a-high)"></b>${tr('Free', 'Свободно')}</span></div>
        <p style="margin-top:12px">${fmt(T().memApp, size(appMb))}</p><div class="h-orange">${T().memProcesses}</div>
        ${rows.map((r, i) => `<div class="row" style="cursor:default"><div class="grow"><div class="nm">${esc(r[0])}${r[1] ? ` <span class="meta">· ${r[1]}</span>` : ''}</div><div class="meta">${size(r[2])} · CPU ${r[3]}%</div></div>${i === 0 ? '' : `<button class="tbtn" data-act="toast" data-arg="notInDemo">${i === 1 ? T().restartAgent : T().stop}</button>`}</div>`).join('')}
        <p style="font-size:12.5px">${T().memHint}</p>`) };
      render();
    },
    speech: (m) => {
      s.overlay = { html: () => {
        const st = s.speech[m];
        const btn = st === 'none' ? `<button class="big-btn" data-act="speechGet" data-arg="${m}">${fmt(T().downloadSize, size(142))}</button>`
          : st === 'loading' ? `<div class="progress"><i style="width:${s.speech.progress}%"></i></div><p style="margin-top:8px">${fmt(T().downloading, s.speech.progress)}</p>`
          : s.speech.chosen === m ? `<div class="check-item"><div class="t">✓ ${T().chosen}</div></div>` : `<button class="big-btn" data-act="speechUse" data-arg="${m}">${T().useIt}</button>`;
        return sheet(`<div class="row" style="cursor:default;padding-left:0"><span style="width:56px;height:56px;display:block">${icon('model_' + m).replace('<svg', '<svg style="width:56px;height:56px"')}</span><div class="grow"><h4>${m === 'gigaam' ? 'GigaAM' : 'Whisper'}</h4></div></div><p>${m === 'gigaam' ? T().gigaamText : T().whisperText}</p>${btn}`);
      } };
      render();
    },
    speechGet: (m) => {
      s.speech[m] = 'loading';
      s.speech.progress = 0;
      const step = () => later(160, () => { s.speech.progress = Math.min(100, s.speech.progress + 7); if (s.speech.progress >= 100) s.speech[m] = 'ready'; render(); if (s.speech[m] === 'loading') step(); });
      step();
      render();
    },
    speechUse: (m) => { s.speech.chosen = m; render(); },
    // shell
    drawer: () => { s.drawer = !s.drawer; render(); },
    tab: (t) => { s.tab = t; render(); },
    folder: (f) => { s.open[f] = s.folder === f ? !s.open[f] : true; s.folder = f; render(); },
    openChat,
    newChat,
    refresh: () => toast(tr('Chats are up to date', 'Чаты обновлены')),
    addFolder: () => {
      s.overlay = { html: () => dialog(T().newFolder, '', `<button class="tbtn" data-act="closeOverlay">${T().cancel}</button><button class="tbtn" data-act="addFolderOk">${T().add}</button>`, `<input class="tf" data-input="folderName" placeholder="${T().mcpName}" value="">`) };
      render();
      focusInput('folderName');
    },
    addFolderOk: () => {
      const v = (screen.querySelector('[data-input=folderName]')?.value || '').trim().replace(/[\\/]/g, '-');
      if (v && !s.folders.includes(v)) { s.folders.push(v); s.open[v] = true; s.folder = v; }
      s.overlay = null;
      render();
    },
    toggleTool: (i) => {
      const list = (s.tab === 'mcp' ? s.mcp : s.plugins)[s.agent];
      list[i].on = !list[i].on;
      s.needsRestart = true;
      render();
    },
    removeTool: (i) => {
      const isMcp = s.tab === 'mcp';
      const list = (isMcp ? s.mcp : s.plugins)[s.agent];
      const name = list[i].name;
      s.overlay = { html: () => dialog(fmt(T().removeTitle, esc(name)), fmt(T().removeMcp, AGENTS[s.agent].name), `<button class="tbtn" data-act="closeOverlay">${T().cancel}</button><button class="tbtn" data-act="removeToolOk" data-arg="${i}">${T().remove}</button>`) };
      render();
    },
    removeToolOk: (i) => { (s.tab === 'mcp' ? s.mcp : s.plugins)[s.agent].splice(Number(i), 1); s.overlay = null; s.needsRestart = true; render(); },
    addTool: () => {
      const a = AGENTS[s.agent].name;
      if (s.tab === 'plugins') {
        const offers = ['code-review', 'pr-review-toolkit', 'feature-dev', 'security-guidance'].filter((n) => !s.plugins[s.agent].some((p) => p.name === n));
        s.overlay = { html: () => sheet(`<h4>${tr('New plugin for', 'Новый плагин для')} ${a}</h4>${offers.map((n) => `<div class="row" data-act="installPlugin" data-arg="${n}"><span class="ico">${icon('plug')}</span><div class="grow"><div class="nm">${n}</div><div class="meta">claude-plugins-official</div></div><span class="tbtn">${tr('Install', 'Установить')}</span></div>`).join('') || `<p>${tr('The marketplaces offer no other plugins.', 'В маркетплейсах больше нет плагинов.')}</p>`}`) };
      } else {
        s.overlay = { html: () => dialog(fmt(T().addMcp, a), '', `<button class="tbtn" data-act="closeOverlay">${T().cancel}</button><button class="tbtn" data-act="addMcpOk">${T().add}</button>`,
          `<input class="tf" data-input="mcpName" placeholder="${T().mcpName}" value="github"><input class="tf" data-input="mcpTarget" placeholder="${T().mcpTarget}" value="https://api.githubcopilot.com/mcp/"><div class="hint">${T().mcpTargetHint}</div>`) };
      }
      render();
    },
    installPlugin: (n) => { s.plugins[s.agent].push({ name: n, from: 'claude-plugins-official', on: true }); s.overlay = null; s.needsRestart = true; render(); },
    addMcpOk: () => {
      const name = (screen.querySelector('[data-input=mcpName]')?.value || '').trim();
      const target = (screen.querySelector('[data-input=mcpTarget]')?.value || '').trim();
      if (name && target) { s.mcp[s.agent].push({ name, target, on: true }); s.needsRestart = true; }
      s.overlay = null;
      render();
    },
    restart: restartAgent,
    agentMenu: (_, el) => openMenu(el, () => ORDER.map((id) => ({ act: 'pickAgent', arg: id, img: AGENTS[id].img, label: AGENTS[id].name, cur: id === s.agent }))),
    pickAgent: (id) => {
      if (id === s.agent) { s.overlay = null; render(); return; }
      s.overlay = null;
      openAgent(id);
    },
    model: () => { s.drawer = false; openModelMenu(); },
    effort: () => { s.drawer = false; openEffortMenu(); },
    attach: () => {
      const f = T().fileNames;
      s.overlay = { html: () => sheet(`<h4>${T().attach}</h4><p>${T().attachText}</p><div class="h-orange">${T().fromPhone}</div>
        <div class="row" data-act="attachPick" data-arg="${f.video}"><span class="ico">${icon('movie')}</span><div class="grow"><div class="nm">${f.video}</div><div class="meta">Movies · ${size(182)}</div></div></div>
        <div class="row" data-act="attachPick" data-arg="${f.photo}"><span class="ico">${icon('image')}</span><div class="grow"><div class="nm">${f.photo}</div><div class="meta">DCIM · ${size(3.1)}</div></div></div>
        <div class="row" data-act="attachPick" data-arg="${f.voice}"><span class="ico">${icon('music')}</span><div class="grow"><div class="nm">${f.voice}</div><div class="meta">Recordings · ${size(1.4)}</div></div></div>`) };
      render();
    },
    attachPick: (n) => { if (!s.attachments.includes(n)) s.attachments.push(n); s.overlay = null; render(); },
    unattach: (i) => { s.attachments.splice(Number(i), 1); render(); },
    connectors: () => { s.tab = 'mcp'; if (s.kind === 'phone') s.drawer = true; render(); },
    more: (_, el) => openMenu(el, () => [
      { act: 'menuNew', icon: 'add', label: T().newChat },
      { act: 'menuResume', icon: 'chat', label: T().pastChats },
      { act: 'menuSlash', arg: '/compact', icon: 'refresh', label: T().compact },
      { act: 'menuSlash', arg: '/login', icon: 'link', label: T().login },
      { act: 'menuWithout', icon: 'terminal', label: T().without },
    ]),
    menuNew: () => { s.overlay = null; newChat(); },
    menuResume: () => { s.overlay = null; openResume(); },
    menuSlash: (c) => { s.overlay = null; slash(c); },
    menuWithout: () => { s.overlay = null; s.easy = false; render(); },
    key: (k) => key(k),
    mic: () => (s.rec === 'rec' ? stopMic() : s.rec ? null : startMic()),
    send,
    // files
    fileOpen: (n) => {
      const item = (FS[s.path] || []).find((f) => f[0] === n);
      if (item && item[1] === 'd') { s.path = `${s.path}/${n}`; render(); } else toast(T().opensInApp);
    },
    fileMenu: (n, el) => openMenu(el, () => [
      { act: 'toast', arg: 'demoFilesStay', icon: 'link', label: T().share },
      { act: 'toast', arg: 'demoFilesStay', icon: 'download', label: T().saveToPhone },
      { act: 'toast', arg: 'demoFilesStay', icon: 'file', label: T().rename },
      { act: 'toast', arg: 'demoFilesStay', icon: 'delete', label: T().delete },
    ]),
    up: () => { s.path = s.path.replace(/\/[^/]+$/, '') || '/root'; render(); },
    hidden: () => { s.hidden = !s.hidden; render(); },
    // terminal
    xfocus: () => focusInput('xterm'),
    xkey: (k) => {
      if (k === '↑' && s.xhist.length) { s.xinput = s.xhist[s.xhist.length - 1]; render(); }
      else if (['-', '/', '|'].includes(k)) { s.xinput += k; render(); }
      else if (k === 'Esc') { s.xinput = ''; render(); }
      focusInput('xterm');
    },
    // settings
    lang: (v) => {
      s.langPick = v;
      const real = v === 'system' ? (navigator.language || 'en').toLowerCase().startsWith('ru') ? 'ru' : 'en' : v;
      onLang?.(real);
      render();
    },
    setting: (k) => { s[k] = !(s[k] ?? (k !== 'phoneFiles')); render(); },
    // cleanup
    cleanPick: (k) => { const it = s.clean.items.find((i) => i.k === k); it.on = !it.on; render(); },
    cleanGo: () => {
      const total = s.clean.items.filter((i) => i.on).reduce((n, i) => n + i.mb, 0);
      s.overlay = { html: () => dialog(fmt(T().deleteTitle, size(total)), T().deleteText, `<button class="tbtn" data-act="closeOverlay">${T().cancel}</button><button class="tbtn" data-act="cleanOk">${T().delete}</button>`) };
      render();
    },
    cleanOk: () => { const total = s.clean.items.filter((i) => i.on).reduce((n, i) => n + i.mb, 0); s.clean = { state: 'done', freed: total, items: [] }; s.overlay = null; render(); },
  };

  // ---------- render ----------
  function focusInput(name) {
    const el = screen.querySelector(`[data-input="${name}"]`);
    if (el) { el.focus({ preventScroll: true }); const n = el.value.length; try { el.setSelectionRange(n, n); } catch { /* not a text field */ } }
  }
  function render() {
    const ae = document.activeElement;
    const keep = ae && screen.contains(ae) && ae.dataset.input ? { name: ae.dataset.input, pos: ae.selectionStart } : null;
    const page = { home, starting, shell, files, terminal: xterm, settings, updates, cleanup }[s.screen]();
    screen.innerHTML = `${sysbar()}<div class="app">${page}${overlayHtml()}${s.toast ? `<div class="toast">${esc(s.toast)}</div>` : ''}</div>${navbar()}`;
    const term = screen.querySelector('#term');
    if (term) term.scrollTop = term.scrollHeight;
    const xt = screen.querySelector('#xterm');
    if (xt) xt.scrollTop = xt.scrollHeight;
    if (keep) {
      const el = screen.querySelector(`[data-input="${keep.name}"]`);
      if (el) { el.focus({ preventScroll: true }); try { el.setSelectionRange(keep.pos, keep.pos); } catch { /* not a text field */ } }
    }
  }

  screen.addEventListener('click', (e) => {
    const el = e.target.closest('[data-act]');
    if (!el || !screen.contains(el)) return;
    // a click inside a dialog or sheet, away from its buttons, must not close it
    if (el.classList.contains('overlay') && e.target.closest('[data-stop]')) return;
    e.preventDefault();
    ACTS[el.dataset.act]?.(el.dataset.arg, el);
  });
  screen.addEventListener('input', (e) => {
    const name = e.target.dataset.input;
    if (name === 'shell') {
      const wasSlash = s.input.startsWith('/');
      s.input = e.target.value;
      if (wasSlash || s.input.startsWith('/')) paintTerm();
    } else if (name === 'xterm') s.xinput = e.target.value;
  });
  screen.addEventListener('keydown', (e) => {
    const name = e.target.dataset?.input;
    if (e.key === 'Enter' && name === 'shell') { e.preventDefault(); send(); }
    if (e.key === 'Enter' && name === 'xterm') { e.preventDefault(); if (s.xbusy) return; const v = s.xinput; s.xinput = ''; runX(v); }
    if (e.key === 'ArrowUp' && name === 'xterm' && s.xhist.length) { e.preventDefault(); s.xinput = s.xhist[s.xhist.length - 1]; render(); focusInput('xterm'); }
    if (e.key === 'Escape' && name === 'shell') { e.preventDefault(); key('esc'); }
    if (e.key === 'Enter' && (name === 'mcpName' || name === 'mcpTarget')) { e.preventDefault(); ACTS.addMcpOk(); }
    if (e.key === 'Enter' && name === 'folderName') { e.preventDefault(); ACTS.addFolderOk(); }
  });
  setInterval(() => { const t = screen.querySelector('.sysbar span'); if (t) t.textContent = now(); }, 20000);

  render();
  onScreen?.('home');

  return {
    setLang(l) { L = l; render(); },
    setDevice(k) { s.kind = k; s.drawer = false; s.overlay = null; render(); },
    hint(kind, i) {
      if (kind === 'home') { if (i === 0) openAgent('claude'); else if (i === 1) go('terminal'); else ACTS.files(); return; }
      if (kind === 'terminal') { const c = STRINGS[L].hints.terminal[i]; s.xinput = ''; runX(c); return; }
      if (kind === 'other') { go('home'); return; }
      if (kind === 'shell') {
        if (s.busy) interrupt();
        s.menu = null;
        if (!s.easy) s.easy = true;
        if (i === 3) { startMic(); later(2600, () => { if (s.rec === 'rec') stopMic(); }); return; }
        if (i === 0 && !s.attachments.length) s.attachments.push(T().fileNames.video);
        s.input = STRINGS[L].hints.shell[i];
        render();
        later(450, send);
      }
    },
  };
}
