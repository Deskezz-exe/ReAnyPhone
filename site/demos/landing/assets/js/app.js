/* ==========================================================================
   СЛОЙ — интерактив лендинга
   Без внешних библиотек. Звук пульта синтезируется через Web Audio API.
   ========================================================================== */
(() => {
  'use strict';

  // Класс включает анимации появления и вступительную анимацию hero.
  // Он ставится здесь, а не в <head>, чтобы при сбое загрузки скрипта контент остался видимым.
  document.documentElement.classList.add('js');

  const $ = (selector, context = document) => context.querySelector(selector);
  const $$ = (selector, context = document) => Array.from(context.querySelectorAll(selector));
  const clamp = (value, min, max) => Math.min(max, Math.max(min, value));
  const reduceMotion = window.matchMedia('(prefers-reduced-motion: reduce)');
  const scrollBehavior = () => (reduceMotion.matches ? 'auto' : 'smooth');

  /* ------------------------------------------------------------------------
     Тарифы: общие данные для секции цен и формы доступа
     ------------------------------------------------------------------------ */
  const PLANS = {
    trial: {
      name: 'Проба',
      monthly: 0,
      annual: 0,
      notes: {
        monthly: 'Без карты и пробного периода',
        annual: 'Без карты и пробного периода'
      }
    },
    field: {
      name: 'Поле',
      monthly: 349,
      annual: 279,
      notes: {
        monthly: 'при оплате за месяц',
        annual: 'при оплате за год · 3 348 ₽'
      }
    },
    studio: {
      name: 'Студия',
      monthly: 890,
      annual: 712,
      notes: {
        monthly: 'при оплате за месяц',
        annual: 'при оплате за год · 8 544 ₽'
      }
    }
  };

  const numberFormatter = new Intl.NumberFormat('ru-RU');

  function formatNumber(value) {
    return numberFormatter.format(value);
  }

  function priceFor(planKey, billing) {
    const plan = PLANS[planKey];
    return billing === 'annual' ? plan.annual : plan.monthly;
  }

  function offerLine(planKey, billing, prefix) {
    const plan = PLANS[planKey];
    const price = priceFor(planKey, billing);
    if (price === 0) return `${prefix}${plan.name} · 0 ₽`;
    const suffix = billing === 'annual' ? ' при оплате за год' : '';
    return `${prefix}${plan.name} · ${formatNumber(price)} ₽/мес${suffix}`;
  }

  /* ------------------------------------------------------------------------
     Шапка: фон при скролле + подсветка активного раздела
     ------------------------------------------------------------------------ */
  function initHeader() {
    const header = $('#site-header');
    if (!header) return;

    const navLinks = $$('.nav__link');
    const watched = navLinks
      .map((link) => ({ link, section: $(link.getAttribute('href')) }))
      .filter((item) => item.section);

    let ticking = false;

    const update = () => {
      const y = window.scrollY;
      header.classList.toggle('is-scrolled', y > 12);

      const probe = y + window.innerHeight * 0.38;
      let currentId = '';
      watched.forEach(({ section }) => {
        const top = section.getBoundingClientRect().top + y;
        if (top <= probe) currentId = section.id;
      });
      navLinks.forEach((link) => {
        link.classList.toggle('is-active', link.getAttribute('href') === `#${currentId}`);
      });
      ticking = false;
    };

    const onScroll = () => {
      if (ticking) return;
      ticking = true;
      window.requestAnimationFrame(update);
    };

    update();
    window.addEventListener('scroll', onScroll, { passive: true });
    window.addEventListener('resize', onScroll);
  }

  /* ------------------------------------------------------------------------
     Мобильное меню: фокус-трап, Escape, блокировка прокрутки
     ------------------------------------------------------------------------ */
  function initMobileMenu() {
    const menu = $('#mobile-menu');
    const toggle = $('#menu-toggle');
    const closeBtn = $('#menu-close');
    if (!menu || !toggle) return;

    const background = [$('#site-header'), $('#main'), $('.footer')].filter(Boolean);
    let lastFocused = null;

    const focusable = () =>
      $$('a[href], button:not([disabled])', menu).filter((el) => el.offsetParent !== null);

    const setOpen = (open) => {
      if (open) lastFocused = document.activeElement;

      menu.classList.toggle('is-open', open);
      toggle.setAttribute('aria-expanded', String(open));
      menu.setAttribute('aria-hidden', String(!open));
      menu.inert = !open;
      document.body.classList.toggle('is-locked', open);
      background.forEach((el) => {
        el.inert = open;
      });

      if (open) {
        const first = focusable()[0];
        if (first) first.focus({ preventScroll: true });
      } else if (lastFocused && typeof lastFocused.focus === 'function') {
        lastFocused.focus({ preventScroll: true });
        lastFocused = null;
      }
    };

    menu.inert = true;

    toggle.addEventListener('click', () => setOpen(true));
    if (closeBtn) closeBtn.addEventListener('click', () => setOpen(false));

    $$('[data-menu-link]', menu).forEach((link) => {
      link.addEventListener('click', () => setOpen(false));
    });

    document.addEventListener('keydown', (event) => {
      if (!menu.classList.contains('is-open')) return;

      if (event.key === 'Escape') {
        event.preventDefault();
        setOpen(false);
        return;
      }

      if (event.key !== 'Tab') return;
      const items = focusable();
      if (!items.length) return;
      const first = items[0];
      const last = items[items.length - 1];

      if (event.shiftKey && document.activeElement === first) {
        event.preventDefault();
        last.focus();
      } else if (!event.shiftKey && document.activeElement === last) {
        event.preventDefault();
        first.focus();
      }
    });

    window.addEventListener('resize', () => {
      if (window.innerWidth > 1080 && menu.classList.contains('is-open')) setOpen(false);
    });
  }

  /* ------------------------------------------------------------------------
     Появление блоков при скролле
     ------------------------------------------------------------------------ */
  function initReveal() {
    const items = $$('[data-reveal]');
    if (!items.length) return;

    if (reduceMotion.matches || !('IntersectionObserver' in window)) {
      items.forEach((item) => item.classList.add('is-visible'));
      return;
    }

    const observer = new IntersectionObserver(
      (entries, obs) => {
        entries.forEach((entry) => {
          if (!entry.isIntersecting) return;
          entry.target.classList.add('is-visible');
          obs.unobserve(entry.target);
        });
      },
      { threshold: 0.12, rootMargin: '0px 0px -6% 0px' }
    );

    items.forEach((item) => observer.observe(item));
  }

  /* ------------------------------------------------------------------------
     Волны: детерминированная генерация формы сигнала
     ------------------------------------------------------------------------ */
  function waveShape(t, seed) {
    const noise = (k) => {
      const x = Math.sin(t * 437.31 + k * 91.7 + seed * 17.13) * 43758.5453;
      return x - Math.floor(x);
    };

    const edge = Math.pow(Math.max(0, Math.sin(Math.PI * clamp(t, 0, 1))), 0.28);
    const phrase = 0.5 + 0.5 * Math.sin(t * Math.PI * 5.2 + seed * 1.3);
    const syllable = 0.55 + 0.45 * Math.sin(t * 47 + seed * 2.1);
    const gap = 0.5 + 0.5 * Math.sin(t * Math.PI * 2.4 + seed * 0.7 + 1.2);

    let value =
      0.2 +
      0.74 *
        edge *
        (0.36 + 0.34 * Math.abs(phrase) + 0.3 * Math.abs(syllable)) *
        (0.42 + 0.58 * Math.pow(gap, 0.65));
    value += (noise(3) - 0.5) * 0.24;

    return clamp(value, 0.08, 1);
  }

  function renderBars(container, count, seed, barClass) {
    const fragment = document.createDocumentFragment();
    for (let i = 0; i < count; i += 1) {
      const t = count === 1 ? 0.5 : i / (count - 1);
      const height = waveShape(t, seed);
      const bar = document.createElement('i');
      if (barClass) bar.className = barClass;
      bar.style.setProperty('--h', `${(height * 100).toFixed(1)}%`);
      bar.style.setProperty('--o', (0.62 + height * 0.36).toFixed(2));
      fragment.appendChild(bar);
    }
    container.replaceChildren(fragment);
  }

  function initWaves() {
    // Мини-волны в телефоне и в записи полевого журнала
    $$('.mini-wave[data-wave]').forEach((el) => {
      const seed = Number(el.dataset.wave) || 1;
      const count = Number(el.dataset.bars) || 40;
      renderBars(el, count, seed, null);
    });

    // Волны слоёв пульта: количество тактов зависит от ширины
    const layerSeeds = { rain: 2.3, tram: 7.1, voices: 12.7, wind: 19.4 };
    const layers = $$('.layer[data-layer]');
    if (!layers.length) return;

    const rebuild = (force = false) => {
      layers.forEach((layer) => {
        const id = layer.dataset.layer;
        const wave = $('.layer__wave', layer);
        const bars = $('.layer__bars', layer);
        if (!wave || !bars) return;
        const width = wave.clientWidth;
        if (!width) return;
        const count = clamp(Math.round(width / 4.2), 44, 150);
        if (!force && Number(bars.dataset.count) === count) return;
        bars.dataset.count = String(count);
        renderBars(bars, count, layerSeeds[id] || 3, 'layer__bar');
      });
    };

    rebuild(true);

    let rafId = 0;
    const schedule = () => {
      if (rafId) return;
      rafId = window.requestAnimationFrame(() => {
        rafId = 0;
        rebuild(false);
      });
    };

    if ('ResizeObserver' in window) {
      const ro = new ResizeObserver(schedule);
      layers.forEach((layer) => ro.observe(layer));
    } else {
      window.addEventListener('resize', schedule);
    }
  }

  /* ------------------------------------------------------------------------
     Звуковой пульт
     ------------------------------------------------------------------------ */
  function initMixer() {
    const mixer = $('#mixer');
    if (!mixer) return;

    const LAYER_IDS = ['rain', 'tram', 'voices', 'wind'];
    const LOOP_SECONDS = 24;
    const MASTER_LEVEL = 0.8;
    const AudioCtor = window.AudioContext || window.webkitAudioContext;

    const PRESETS = {
      yard: {
        name: 'Двор после дождя',
        levels: { rain: 82, tram: 28, voices: 36, wind: 44 },
        muted: {}
      },
      tram: {
        name: 'Ночной трамвай',
        levels: { rain: 22, tram: 84, voices: 14, wind: 50 },
        muted: {}
      },
      cafe: {
        name: 'Утро в кофейне',
        levels: { rain: 30, tram: 0, voices: 84, wind: 16 },
        muted: { tram: true }
      }
    };

    const playBtn = $('#play-toggle');
    const presetNameEl = $('#mixer-preset-name');
    const stateLabelEl = $('#mixer-state-label');
    const timeEl = $('#time-current');
    const heroPlay = $('#hero-play');
    const heroLabel = $('#hero-play-label');
    const presetBtns = $$('.preset', mixer);
    const footNote = $('.mixer__foot span', mixer);

    const state = {
      playing: false,
      started: false,
      supported: Boolean(AudioCtor),
      preset: 'yard',
      levels: {},
      muted: {},
      lastAudible: {},
      progress: 0
    };

    const layers = {};
    LAYER_IDS.forEach((id) => {
      const root = $(`.layer[data-layer="${id}"]`, mixer);
      if (!root) return;
      const range = $('.layer__range', root);
      const output = $('.layer__db', root);
      const mute = $('.layer__mute', root);
      const title = $('h3', root) ? $('h3', root).textContent : id;

      layers[id] = { id, root, range, output, mute, title };
      state.levels[id] = Number(range.value);
      state.muted[id] = false;
      state.lastAudible[id] = Number(range.value) || 50;
    });

    /* ----- Audio graph (built lazily on first play) ----- */
    let ctx = null;
    let master = null;
    let engines = {};
    let timers = [];

    const rand = (min, max) => min + Math.random() * (max - min);
    const now = () => (ctx ? ctx.currentTime : 0);

    function makeNoiseBuffer(context) {
      const length = Math.floor(context.sampleRate * 4);
      const buffer = context.createBuffer(2, length, context.sampleRate);
      for (let channel = 0; channel < 2; channel += 1) {
        const data = buffer.getChannelData(channel);
        let brown = 0;
        for (let i = 0; i < length; i += 1) {
          const white = Math.random() * 2 - 1;
          brown = (brown + 0.02 * white) / 1.02;
          data[i] = white * 0.62 + brown * 2.6;
        }
      }
      return buffer;
    }

    function makeGain(context, value) {
      const node = context.createGain();
      node.gain.value = value;
      return node;
    }

    function makeFilter(context, type, frequency, q) {
      const node = context.createBiquadFilter();
      node.type = type;
      node.frequency.value = frequency;
      node.Q.value = q;
      return node;
    }

    function makeNoise(context, buffer, offset) {
      const source = context.createBufferSource();
      source.buffer = buffer;
      source.loop = true;
      source.start(0, offset % 4);
      return source;
    }

    function addLfo(context, frequency, depth, param) {
      const osc = context.createOscillator();
      osc.type = 'sine';
      osc.frequency.value = frequency;
      const amp = makeGain(context, depth);
      osc.connect(amp);
      amp.connect(param);
      osc.start();
    }

    function pannedOutput(context, source, pan) {
      if (typeof context.createStereoPanner !== 'function') return source;
      const panner = context.createStereoPanner();
      panner.pan.value = pan;
      source.connect(panner);
      return panner;
    }

    function buildRain(context, buffer) {
      const output = makeGain(context, 1);
      const source = makeNoise(context, buffer, 0.65);
      const hp = makeFilter(context, 'highpass', 520, 0.6);
      const lp = makeFilter(context, 'lowpass', 5200, 0.5);
      const bed = makeGain(context, 0.42);

      source.connect(hp);
      hp.connect(lp);
      lp.connect(bed);
      bed.connect(output);
      addLfo(context, 0.09, 900, lp.frequency);

      const drop = () => {
        const t = now() + 0.03;
        const osc = context.createOscillator();
        osc.type = Math.random() < 0.35 ? 'triangle' : 'sine';
        const f0 = rand(1500, 4200);
        osc.frequency.setValueAtTime(f0, t);
        osc.frequency.exponentialRampToValueAtTime(f0 * rand(0.42, 0.62), t + rand(0.035, 0.07));

        const env = makeGain(context, 0.0001);
        env.gain.setValueAtTime(0.0001, t);
        env.gain.linearRampToValueAtTime(rand(0.035, 0.13), t + 0.004);
        env.gain.exponentialRampToValueAtTime(0.0001, t + rand(0.05, 0.13));

        osc.connect(env);
        pannedOutput(context, env, rand(-0.85, 0.85)).connect(output);
        osc.start(t);
        osc.stop(t + 0.2);
      };

      return { output, drop };
    }

    function buildTram(context, buffer) {
      const output = makeGain(context, 1);
      const lp = makeFilter(context, 'lowpass', 210, 1.1);
      const drive = makeGain(context, 0.55);
      lp.connect(drive);
      drive.connect(output);

      const osc1 = context.createOscillator();
      osc1.type = 'sawtooth';
      osc1.frequency.value = 47;
      const g1 = makeGain(context, 0.44);
      osc1.connect(g1);
      g1.connect(lp);
      osc1.start();

      const osc2 = context.createOscillator();
      osc2.type = 'sawtooth';
      osc2.frequency.value = 94;
      osc2.detune.value = 11;
      const g2 = makeGain(context, 0.13);
      osc2.connect(g2);
      g2.connect(lp);
      osc2.start();

      const osc3 = context.createOscillator();
      osc3.type = 'triangle';
      osc3.frequency.value = 141;
      const g3 = makeGain(context, 0.05);
      osc3.connect(g3);
      g3.connect(lp);
      osc3.start();

      const rumble = makeNoise(context, buffer, 1.9);
      const rumbleLp = makeFilter(context, 'lowpass', 130, 0.8);
      const rumbleGain = makeGain(context, 0.6);
      rumble.connect(rumbleLp);
      rumbleLp.connect(rumbleGain);
      rumbleGain.connect(output);

      addLfo(context, 0.12, 60, lp.frequency);
      addLfo(context, 0.17, 0.1, drive.gain);

      // Двойной трамвайный звонок
      const bell = () => {
        const t0 = now() + 0.06;
        [0, 0.28].forEach((offset, strike) => {
          const t = t0 + offset;
          [1, 2.01].forEach((mult, partial) => {
            const osc = context.createOscillator();
            osc.type = 'sine';
            osc.frequency.value = 1180 * mult * (partial ? 1.002 : 1);
            const env = makeGain(context, 0.0001);
            const peak = (partial === 0 ? 0.075 : 0.025) * (strike === 0 ? 1 : 0.85);
            env.gain.setValueAtTime(0.0001, t);
            env.gain.linearRampToValueAtTime(peak, t + 0.006);
            env.gain.exponentialRampToValueAtTime(0.0001, t + (partial === 0 ? 0.9 : 0.45));
            osc.connect(env);
            pannedOutput(context, env, 0.25).connect(output);
            osc.start(t);
            osc.stop(t + 1);
          });
        });
      };

      return { output, bell };
    }

    function buildVoices(context, buffer) {
      const output = makeGain(context, 1);

      // «Разговор» за стеклом: несколько шумовых формант с медленной артикуляцией
      const bands = [
        { freq: 330, q: 1.1, gain: 2.4, lfo: 0.23, depth: 0.8, offset: 0.2 },
        { freq: 620, q: 1.5, gain: 2.1, lfo: 0.37, depth: 0.7, offset: 0.8 },
        { freq: 1080, q: 2.0, gain: 1.4, lfo: 0.29, depth: 0.45, offset: 1.3 },
        { freq: 1900, q: 3.0, gain: 0.7, lfo: 0.41, depth: 0.2, offset: 2.2 }
      ];

      bands.forEach((band, index) => {
        const source = makeNoise(context, buffer, band.offset);
        const bp = makeFilter(context, 'bandpass', band.freq, band.q);
        const env = makeGain(context, band.gain);
        source.connect(bp);
        bp.connect(env);
        env.connect(output);
        addLfo(context, band.lfo, band.depth, env.gain);
        addLfo(context, band.lfo * 2.7 + index * 0.11, band.depth * 0.4, env.gain);
      });

      const room = makeNoise(context, buffer, 2.7);
      const roomLp = makeFilter(context, 'lowpass', 260, 0.6);
      const roomGain = makeGain(context, 0.9);
      room.connect(roomLp);
      roomLp.connect(roomGain);
      roomGain.connect(output);

      // Звон посуды
      const clink = () => {
        const t = now() + 0.03;
        const base = rand(2300, 3600);
        [1, 2.76].forEach((mult, partial) => {
          const osc = context.createOscillator();
          osc.type = 'sine';
          osc.frequency.value = base * mult;
          const env = makeGain(context, 0.0001);
          env.gain.setValueAtTime(0.0001, t);
          env.gain.linearRampToValueAtTime(partial === 0 ? 0.11 : 0.04, t + 0.004);
          env.gain.exponentialRampToValueAtTime(0.0001, t + (partial === 0 ? 0.32 : 0.14));
          osc.connect(env);
          pannedOutput(context, env, rand(-0.6, 0.6)).connect(output);
          osc.start(t);
          osc.stop(t + 0.4);
        });
      };

      return { output, clink };
    }

    function buildWind(context, buffer) {
      const output = makeGain(context, 1);
      const source = makeNoise(context, buffer, 3.3);
      const bp = makeFilter(context, 'bandpass', 420, 1.3);
      const env = makeGain(context, 1.9);
      source.connect(bp);
      bp.connect(env);
      env.connect(output);

      addLfo(context, 0.07, 190, bp.frequency);
      addLfo(context, 0.11, 0.85, env.gain);

      const low = makeNoise(context, buffer, 0.4);
      const lp = makeFilter(context, 'lowpass', 170, 0.7);
      const lowGain = makeGain(context, 0.5);
      low.connect(lp);
      lp.connect(lowGain);
      lowGain.connect(output);

      addLfo(context, 0.05, 45, lp.frequency);

      return { output };
    }

    function buildAudio() {
      ctx = new AudioCtor({ latencyHint: 'interactive' });
      master = makeGain(ctx, 0);
      const compressor = ctx.createDynamicsCompressor();
      compressor.threshold.value = -18;
      compressor.knee.value = 18;
      compressor.ratio.value = 3;
      compressor.attack.value = 0.01;
      compressor.release.value = 0.25;
      master.connect(compressor);
      compressor.connect(ctx.destination);

      const buffer = makeNoiseBuffer(ctx);
      engines = {
        rain: buildRain(ctx, buffer),
        tram: buildTram(ctx, buffer),
        voices: buildVoices(ctx, buffer),
        wind: buildWind(ctx, buffer)
      };

      LAYER_IDS.forEach((id) => {
        const engine = engines[id];
        if (!engine) return;
        engine.output.connect(master);
        engine.output.gain.value = layerGain(id);
      });
    }

    function layerGain(id) {
      if (state.muted[id]) return 0;
      return Math.pow(clamp(state.levels[id], 0, 100) / 100, 1.5);
    }

    function applyAudioLevel(id, immediate = false) {
      if (!ctx || !engines[id]) return;
      const target = layerGain(id);
      const t = ctx.currentTime;
      const param = engines[id].output.gain;
      param.cancelScheduledValues(t);
      if (immediate) {
        param.setValueAtTime(target, t);
      } else {
        param.setTargetAtTime(target, t, 0.055);
      }
    }

    function startTimers() {
      clearTimers();
      const queue = (fn, minMs, maxMs) => {
        const tick = () => {
          if (!state.playing || !ctx) return;
          fn();
          timers.push(window.setTimeout(tick, rand(minMs, maxMs)));
        };
        timers.push(window.setTimeout(tick, rand(minMs, maxMs)));
      };
      queue(() => engines.rain.drop(), 65, 260);
      queue(() => engines.tram.bell(), 6500, 12500);
      queue(() => engines.voices.clink(), 1500, 4200);
    }

    function clearTimers() {
      timers.forEach((id) => window.clearTimeout(id));
      timers = [];
    }

    /* ----- Transport & progress ----- */
    let rafId = 0;
    let lastFrame = 0;
    let lastSecondShown = -1;

    function formatTime(seconds) {
      const total = Math.max(0, Math.floor(seconds));
      const mins = Math.floor(total / 60);
      const secs = total % 60;
      return `${mins}:${String(secs).padStart(2, '0')}`;
    }

    function updateProgressUI() {
      const progress = state.progress / LOOP_SECONDS;
      mixer.style.setProperty('--progress', progress.toFixed(4));
      const sec = Math.floor(state.progress);
      if (sec !== lastSecondShown) {
        lastSecondShown = sec;
        if (timeEl) timeEl.textContent = formatTime(state.progress);
      }
    }

    function frame(timestamp) {
      if (!state.playing) return;
      if (!lastFrame) lastFrame = timestamp;
      const delta = Math.min(0.1, (timestamp - lastFrame) / 1000);
      lastFrame = timestamp;
      state.progress = (state.progress + delta) % LOOP_SECONDS;
      updateProgressUI();
      rafId = window.requestAnimationFrame(frame);
    }

    function syncTransportUI() {
      const playing = state.playing;
      mixer.classList.toggle('is-playing', playing);
      if (playBtn) {
        playBtn.setAttribute('aria-pressed', String(playing));
        playBtn.setAttribute('aria-label', playing ? 'Остановить звук пульта' : 'Включить звук пульта');
      }
      if (stateLabelEl) {
        stateLabelEl.textContent = playing ? 'Пульт играет · 4 слоя' : 'Полевой пульт · 4 слоя';
      }
      if (heroPlay && heroLabel) {
        heroPlay.classList.toggle('is-playing', playing);
        heroLabel.textContent = playing ? 'Пульт играет' : 'Включить пульт';
        heroPlay.setAttribute('aria-label', playing ? 'Прокрутить к пульту — звук уже играет' : 'Включить звук и перейти к пульту');
      }
    }

    function pause() {
      if (!state.playing) return;
      state.playing = false;
      window.cancelAnimationFrame(rafId);
      rafId = 0;
      lastFrame = 0;
      clearTimers();

      if (ctx && master) {
        const t = ctx.currentTime;
        master.gain.cancelScheduledValues(t);
        master.gain.setTargetAtTime(0, t, 0.06);
        window.setTimeout(() => {
          if (!state.playing && ctx && ctx.state === 'running') {
            ctx.suspend().catch(() => {});
          }
        }, 360);
      }

      syncTransportUI();
    }

    function play() {
      if (!state.supported) return;

      try {
        if (!ctx) buildAudio();
        if (!ctx) return;
        if (ctx.state === 'suspended') ctx.resume().catch(() => {});
      } catch (error) {
        state.supported = false;
        if (playBtn) playBtn.disabled = true;
        if (heroPlay) heroPlay.disabled = true;
        if (footNote) footNote.textContent = 'Не удалось запустить звук в этом браузере — пульт доступен визуально.';
        return;
      }

      state.playing = true;
      state.started = true;
      mixer.classList.add('has-progress');

      const t = ctx.currentTime;
      master.gain.cancelScheduledValues(t);
      master.gain.setTargetAtTime(MASTER_LEVEL, t, 0.08);

      LAYER_IDS.forEach((id) => applyAudioLevel(id, true));
      startTimers();

      lastFrame = 0;
      window.cancelAnimationFrame(rafId);
      rafId = window.requestAnimationFrame(frame);
      syncTransportUI();
    }

    function togglePlay() {
      if (state.playing) pause();
      else play();
    }

    if (playBtn) playBtn.addEventListener('click', togglePlay);

    if (heroPlay) {
      heroPlay.addEventListener('click', () => {
        if (!state.playing) play();
        if (mixer) mixer.scrollIntoView({ behavior: scrollBehavior(), block: 'start' });
      });
    }

    document.addEventListener('visibilitychange', () => {
      if (document.hidden && state.playing) pause();
    });

    /* ----- UI: слои, пресеты, фейдеры ----- */
    function formatDb(value) {
      if (value <= 0) return '−∞ дБ';
      const db = 30 * Math.log10(value / 100);
      if (db > -0.5) return '0 дБ';
      return `−${Math.round(Math.abs(db))} дБ`;
    }

    function renderLayer(id) {
      const layer = layers[id];
      if (!layer) return;
      const value = state.levels[id];
      const muted = Boolean(state.muted[id]);

      layer.range.value = String(value);
      layer.range.style.setProperty('--fill', `${value}%`);
      layer.output.textContent = formatDb(value);
      layer.mute.setAttribute('aria-pressed', String(muted));
      layer.mute.setAttribute(
        'aria-label',
        muted ? `Включить слой «${layer.title}»` : `Выключить слой «${layer.title}»`
      );
      layer.root.classList.toggle('is-silent', muted || value === 0);
    }

    function renderAllLayers() {
      LAYER_IDS.forEach(renderLayer);
    }

    function renderPresetButtons() {
      presetBtns.forEach((btn) => {
        btn.setAttribute('aria-pressed', String(btn.dataset.preset === state.preset));
      });
    }

    function applyPreset(key) {
      const preset = PRESETS[key];
      if (!preset) return;
      state.preset = key;

      LAYER_IDS.forEach((id) => {
        const value = preset.levels[id];
        state.levels[id] = value;
        state.muted[id] = Boolean(preset.muted && preset.muted[id]);
        if (value > 0) state.lastAudible[id] = value;
        renderLayer(id);
        applyAudioLevel(id);
      });

      if (presetNameEl) presetNameEl.textContent = preset.name;
      renderPresetButtons();
    }

    function markCustomMix() {
      state.preset = null;
      if (presetNameEl) presetNameEl.textContent = 'Свой микс';
      renderPresetButtons();
    }

    presetBtns.forEach((btn) => {
      btn.addEventListener('click', () => applyPreset(btn.dataset.preset));
    });

    LAYER_IDS.forEach((id) => {
      const layer = layers[id];
      if (!layer) return;

      layer.range.addEventListener('input', () => {
        const value = clamp(Number(layer.range.value) || 0, 0, 100);
        state.levels[id] = value;
        if (value > 0) {
          state.lastAudible[id] = value;
          if (state.muted[id]) state.muted[id] = false;
        }
        markCustomMix();
        renderLayer(id);
        applyAudioLevel(id);
      });

      layer.mute.addEventListener('click', () => {
        const willMute = !state.muted[id];
        if (!willMute && state.levels[id] === 0) {
          state.levels[id] = state.lastAudible[id] || 50;
        }
        state.muted[id] = willMute;
        markCustomMix();
        renderLayer(id);
        applyAudioLevel(id);
      });
    });

    if (!state.supported) {
      mixer.classList.add('is-unsupported');
      if (playBtn) {
        playBtn.disabled = true;
        playBtn.setAttribute('aria-label', 'Звук в этом браузере недоступен');
      }
      if (heroPlay) {
        heroPlay.disabled = true;
        heroPlay.setAttribute('aria-hidden', 'true');
        heroPlay.tabIndex = -1;
      }
      if (footNote) footNote.textContent = 'Звук в этом браузере недоступен — пульт можно изучить визуально.';
    }

    renderAllLayers();
    renderPresetButtons();
    updateProgressUI();
    syncTransportUI();

    // Небольшой отладочный доступ только по ?debug=1 — помогает проверять звук в тестах
    if (new URLSearchParams(window.location.search).has('debug')) {
      window.__sloyDebug = {
        getState: () => ({
          playing: state.playing,
          preset: state.preset,
          levels: { ...state.levels },
          muted: { ...state.muted },
          progress: state.progress,
          contextState: ctx ? ctx.state : 'none'
        })
      };
    }
  }

  /* ------------------------------------------------------------------------
     Как это работает: доступные табы + синхронизация экранов телефона
     ------------------------------------------------------------------------ */
  function initHow() {
    const tabs = $$('.step');
    const panels = $$('.step-panel');
    const screens = $$('.screen');
    if (!tabs.length) return;

    let active = 0;

    const activate = (index, moveFocus = false) => {
      active = (index + tabs.length) % tabs.length;

      tabs.forEach((tab, i) => {
        const on = i === active;
        tab.classList.toggle('is-active', on);
        tab.setAttribute('aria-selected', String(on));
        tab.tabIndex = on ? 0 : -1;
        if (on && moveFocus) tab.focus();
      });

      panels.forEach((panel, i) => {
        const on = i === active;
        panel.classList.toggle('is-active', on);
        panel.setAttribute('aria-hidden', String(!on));
        panel.inert = !on;
      });

      screens.forEach((screen, i) => {
        const on = i === active;
        screen.classList.toggle('is-active', on);
        screen.setAttribute('aria-hidden', String(!on));
      });
    };

    tabs.forEach((tab, i) => {
      tab.addEventListener('click', () => activate(i));
      tab.addEventListener('keydown', (event) => {
        let next = null;
        if (event.key === 'ArrowRight' || event.key === 'ArrowDown') next = active + 1;
        else if (event.key === 'ArrowLeft' || event.key === 'ArrowUp') next = active - 1;
        else if (event.key === 'Home') next = 0;
        else if (event.key === 'End') next = tabs.length - 1;

        if (next === null) return;
        event.preventDefault();
        activate(next, true);
      });
    });

    activate(0);
  }

  /* ------------------------------------------------------------------------
     Тарифы: переключатель периода и выбор плана
     ------------------------------------------------------------------------ */
  function initPricing() {
    const pricing = $('#pricing');
    if (!pricing) return;

    const billingBtns = $$('.billing__btn', pricing);
    const planBtns = $$('[data-choose-plan]', pricing);
    const priceEls = {};
    const noteEls = {};

    Object.keys(PLANS).forEach((key) => {
      priceEls[key] = $(`[data-price="${key}"]`, pricing);
      noteEls[key] = $(`[data-billing-note="${key}"]`, pricing);
    });

    const state = { plan: 'field', billing: 'monthly' };
    const swapTimers = new WeakMap();

    const emitOffer = () => {
      document.dispatchEvent(
        new CustomEvent('sloy:offer', {
          detail: { plan: state.plan, billing: state.billing }
        })
      );
    };

    const renderBillingButtons = () => {
      billingBtns.forEach((btn) => {
        const on = btn.dataset.billing === state.billing;
        btn.classList.toggle('is-active', on);
        btn.setAttribute('aria-pressed', String(on));
      });
    };

    const updatePrices = (animate = true) => {
      Object.keys(PLANS).forEach((key) => {
        const plan = PLANS[key];
        const el = priceEls[key];
        const noteEl = noteEls[key];
        if (!el) return;

        const nextText = formatNumber(priceFor(key, state.billing));
        const previousTimer = swapTimers.get(el);
        if (previousTimer) window.clearTimeout(previousTimer);

        if (!animate || reduceMotion.matches || el.textContent === nextText) {
          el.textContent = nextText;
          el.classList.remove('is-swapping');
          swapTimers.delete(el);
        } else {
          el.classList.add('is-swapping');
          const snapshot = state.billing;
          const timer = window.setTimeout(() => {
            if (state.billing !== snapshot) return;
            el.textContent = nextText;
            el.classList.remove('is-swapping');
            swapTimers.delete(el);
          }, 160);
          swapTimers.set(el, timer);
        }

        if (noteEl) noteEl.textContent = plan.notes[state.billing];
      });
    };

    const setBilling = (billing, animate = true) => {
      if (!PLANS[state.plan] || (billing !== 'monthly' && billing !== 'annual')) return;
      state.billing = billing;
      renderBillingButtons();
      updatePrices(animate);
      emitOffer();
    };

    billingBtns.forEach((btn) => {
      btn.addEventListener('click', () => setBilling(btn.dataset.billing));
    });

    planBtns.forEach((btn) => {
      btn.addEventListener('click', () => {
        const planKey = btn.dataset.choosePlan;
        if (!PLANS[planKey]) return;
        state.plan = planKey;
        emitOffer();

        const access = $('#access');
        if (!access) return;
        access.scrollIntoView({ behavior: scrollBehavior(), block: 'start' });

        // На устройствах с мышью сразу ставим курсор в поле; на телефоне не вызываем клавиатуру
        // без явного нажатия на поле.
        if (window.matchMedia('(min-width: 900px) and (pointer: fine)').matches) {
          const input = $('#email');
          if (input && !$('#access-form').hidden) {
            window.setTimeout(() => input.focus({ preventScroll: true }), reduceMotion.matches ? 0 : 480);
          }
        }
      });
    });

    renderBillingButtons();
    emitOffer();
  }

  /* ------------------------------------------------------------------------
     FAQ: аккордеон с плавным раскрытием
     ------------------------------------------------------------------------ */
  function initFaq() {
    const items = $$('.faq__item');
    if (!items.length) return;

    const setItem = (item, open) => {
      const trigger = $('.faq__trigger', item);
      const panel = $('.faq__answer', item);
      if (!trigger || !panel) return;

      item.classList.toggle('is-open', open);
      trigger.setAttribute('aria-expanded', String(open));
      panel.setAttribute('aria-hidden', String(!open));
      panel.inert = !open;
    };

    items.forEach((item) => {
      const trigger = $('.faq__trigger', item);
      if (!trigger) return;

      // Начальное состояние: первый пункт открыт, остальные — закрыты
      setItem(item, item.classList.contains('is-open'));

      trigger.addEventListener('click', () => {
        const willOpen = !item.classList.contains('is-open');
        items.forEach((other) => {
          if (other !== item) setItem(other, false);
        });
        setItem(item, willOpen);
      });
    });
  }

  /* ------------------------------------------------------------------------
     Форма доступа: валидация, состояние успеха, связь с выбранным тарифом
     ------------------------------------------------------------------------ */
  function initAccess() {
    const form = $('#access-form');
    if (!form) return;

    const input = $('#email');
    const errorEl = $('#email-error');
    const success = $('#access-success');
    const successEmail = $('#success-email');
    const formSummary = $('#access-summary');
    const successSummary = $('#success-summary');
    const resetBtn = $('#access-reset');
    const submitBtn = $('.access__submit', form);

    let offer = { plan: 'field', billing: 'monthly' };

    const renderSummary = () => {
      const formText = offerLine(offer.plan, offer.billing, 'Выбран тариф: ');
      const successText = offerLine(offer.plan, offer.billing, 'Тариф: ');
      if (formSummary) formSummary.textContent = formText;
      if (successSummary) successSummary.textContent = successText;
    };

    const setError = (message) => {
      if (!errorEl) return;
      errorEl.textContent = message;
      errorEl.hidden = !message;
      if (message) {
        input.setAttribute('aria-invalid', 'true');
        input.focus({ preventScroll: true });
      } else {
        input.removeAttribute('aria-invalid');
      }
    };

    const isValidEmail = (value) => /^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/.test(value);

    document.addEventListener('sloy:offer', (event) => {
      if (!event.detail) return;
      offer = { plan: event.detail.plan, billing: event.detail.billing };
      renderSummary();
    });

    input.addEventListener('input', () => {
      if (errorEl && !errorEl.hidden) setError('');
    });

    form.addEventListener('submit', (event) => {
      event.preventDefault();
      const email = input.value.trim().replace(/\s+/g, '');

      if (!email) {
        setError('Введите почту — на неё придёт приглашение.');
        return;
      }
      if (!isValidEmail(email)) {
        setError('Проверьте адрес: похоже, в нём опечатка.');
        return;
      }

      setError('');
      input.value = email;
      renderSummary();
      if (successEmail) successEmail.textContent = email;

      form.hidden = true;
      success.hidden = false;
      if (submitBtn) submitBtn.blur();
      success.focus({ preventScroll: true });
    });

    if (resetBtn) {
      resetBtn.addEventListener('click', () => {
        success.hidden = true;
        form.hidden = false;
        input.value = '';
        setError('');
        renderSummary();
        input.focus({ preventScroll: true });
      });
    }

    renderSummary();
  }

  /* ------------------------------------------------------------------------
     Запуск
     ------------------------------------------------------------------------ */
  initHeader();
  initMobileMenu();
  initReveal();
  initWaves();
  initMixer();
  initHow();
  initPricing();
  initFaq();
  initAccess();
})();
