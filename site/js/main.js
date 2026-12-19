import { createDemo } from './demo.js';
import { STRINGS } from './strings.js';
import { ICONS } from './icons.js';
import { MADE } from './made.js';

const asked = new URLSearchParams(location.search).get('lang');
const saved = ['en', 'ru'].includes(asked) ? asked : localStorage.getItem('lang');
let lang = saved ||((navigator.language || 'en').toLowerCase().startsWith('ru') ? 'ru' : 'en');
let device = matchMedia('(max-width: 760px)').matches ? 'phone' : 'tablet';
let hintKind = 'home';

const $ = (sel) => document.querySelector(sel);
const deviceEl = $('#device');
const stage = $('#stage');

const CARD_ICONS = [['terminal', '#6B5BD2'], ['keyboard', '#FD6E0C'], ['mic', '#15806F'], ['terminal', '#2B2F36'], ['folder', '#3D7BD9'], ['update', '#D9822B']];

function fit() {
  const w = deviceEl.offsetWidth;
  const h = deviceEl.offsetHeight;
  const room = Math.max(420, window.innerHeight - 90);
  const k = Math.min(1, stage.clientWidth / w, room / h);
  deviceEl.style.transform = `scale(${k})`;
  deviceEl.style.marginLeft = `${Math.max(0, (stage.clientWidth - w * k) / 2)}px`;
  stage.style.height = `${h * k}px`;
}

function paintHints() {
  const box = $('#hints');
  box.innerHTML = '';
  STRINGS[lang].hints[hintKind].forEach((text, i) => {
    const b = document.createElement('button');
    b.type = 'button';
    b.textContent = text;
    b.addEventListener('click', () => demo.hint(hintKind, i));
    box.append(b);
  });
}

function paintMade() {
  const box = $('#made-list');
  const S = STRINGS[lang];
  if (!MADE.length) {
    box.innerHTML = `<div class="made-soon">${S.madeSoon}</div>`;
    box.style.display = 'block';
    return;
  }
  box.style.display = '';
  box.innerHTML = MADE.map((m) => {
    let media = '';
    if (m.type === 'video') media = `<video src="${m.src}" ${m.poster ? `poster="${m.poster}"` : ''} controls playsinline preload="metadata"></video>`;
    else if (m.type === 'iframe') media = `<iframe src="${m.src}" loading="lazy" title="${m.title[lang]}"></iframe>`;
    else media = `<img src="${m.src}" alt="${m.title[lang]}" loading="lazy">`;
    return `<article class="made-item"><div class="media ${m.tall ? 'tall' : ''}">${media}</div><div class="body">
      <h3>${m.title[lang]}</h3><p>${m.text[lang]}</p>
      ${m.prompt ? `<div class="prompt"><span style="color:var(--muted)">${S.madePrompt}:</span> ${m.prompt[lang]}</div>` : ''}
      ${m.open ? `<a class="open" href="${m.open}" target="_blank" rel="noopener">${S.madeOpen} ↗</a>` : ''}</div></article>`;
  }).join('');
}

function paintPage() {
  const S = STRINGS[lang];
  document.documentElement.lang = lang;
  document.querySelectorAll('[data-i18n]').forEach((el) => { el.textContent = S[el.dataset.i18n]; });
  document.querySelectorAll('[data-lang]').forEach((b) => b.classList.toggle('on', b.dataset.lang === lang));
  $('#cards').innerHTML = S.cards.map(([t, p], i) => `<div class="card"><div class="ico" style="background:${CARD_ICONS[i][1]}">${ICONS[CARD_ICONS[i][0]]}</div><h3>${t}</h3><p>${p}</p></div>`).join('');
  $('#steps').innerHTML = S.steps.map((x) => `<li>${x}</li>`).join('');
  paintHints();
  paintMade();
}

function setLang(l) {
  lang = l;
  localStorage.setItem('lang', l);
  paintPage();
  demo.setLang(l);
}

function setDevice(d) {
  device = d;
  deviceEl.className = `device ${d}`;
  document.querySelectorAll('[data-device]').forEach((b) => b.classList.toggle('on', b.dataset.device === d));
  demo.setDevice(d);
  fit();
}

deviceEl.className = `device ${device}`;
const demo = createDemo({
  device,
  screen: $('#screen'),
  lang,
  onScreen: (kind) => { hintKind = kind; paintHints(); },
  onLang: (l) => setLang(l),
});

document.querySelectorAll('[data-lang]').forEach((b) => b.addEventListener('click', () => setLang(b.dataset.lang)));
document.querySelectorAll('[data-device]').forEach((b) => b.addEventListener('click', () => setDevice(b.dataset.device)));
window.addEventListener('resize', fit);
paintPage();
setDevice(device);
