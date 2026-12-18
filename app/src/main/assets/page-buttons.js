// Puts the app's keyboard and microphone buttons in the middle of the agent page's own bar under the chat
// field, styled like the page's buttons, and tells the app whether they found room there. The app runs it
// once per page with __LABELS__ filled in; window.ReAnyPhone is the app.
(function (labels) {
  if (window.__rapBar || !window.ReAnyPhone) return;
  var app = window.ReAnyPhone;
  var HOST = '[data-slot="composer-touch-bar"]';
  var svg = function (path) {
    return '<svg viewBox="0 0 24 24" width="22" height="22" fill="currentColor" aria-hidden="true"><path d="' + path + '"/></svg>';
  };
  var ICONS = {
    mic: svg('M12,14c1.66,0 2.99,-1.34 2.99,-3L15,5c0,-1.66 -1.34,-3 -3,-3S9,3.34 9,5v6c0,1.66 1.34,3 3,3zM17.3,11c0,3 -2.54,5.1 -5.3,5.1S6.7,14 6.7,11H5c0,3.41 2.72,6.23 6,6.72V21h2v-3.28c3.28,-0.48 6,-3.3 6,-6.72h-1.7z'),
    keyboard: svg('M20,5H4c-1.1,0 -1.99,0.9 -1.99,2L2,17c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2V7c0,-1.1 -0.9,-2 -2,-2zM11,8h2v2h-2V8zM11,11h2v2h-2v-2zM8,8h2v2H8V8zM8,11h2v2H8v-2zM7,13H5v-2h2v2zM7,10H5V8h2v2zM16,17H8v-2h8v2zM16,13h-2v-2h2v2zM16,10h-2V8h2v2zM19,13h-2v-2h2v2zM19,10h-2V8h2v2z'),
    keyboardHide: svg('M20,3H4c-1.1,0 -1.99,0.9 -1.99,2L2,15c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2V5c0,-1.1 -0.9,-2 -2,-2zM11,6h2v2h-2V6zM11,9h2v2h-2V9zM8,6h2v2H8V6zM8,9h2v2H8V9zM7,11H5V9h2v2zM7,8H5V6h2v2zM16,15H8v-2h8v2zM16,11h-2V9h2v2zM16,8h-2V6h2v2zM19,11h-2V9h2v2zM19,8h-2V6h2v2zM12,23l4,-4H8l4,4z'),
    stop: svg('M6,6h12v12H6z'),
  };
  var style = document.createElement('style');
  style.textContent = '[data-rap=buttons]{display:flex;align-items:center;justify-content:center;gap:4px}' +
    '[data-rap=buttons] button{display:inline-flex;align-items:center;justify-content:center;gap:6px}' +
    '[data-rap=buttons] .rap-recording{background:#D64545;color:#fff;width:auto;padding:0 12px}' +
    '.rap-spin{width:18px;height:18px;border:2.5px solid currentColor;border-right-color:transparent;' +
    'border-radius:50%;animation:rap-spin .8s linear infinite}@keyframes rap-spin{to{transform:rotate(360deg)}}';
  document.head.appendChild(style);

  var state = { keyboard: false, mic: 'idle', seconds: 0, level: 0 };
  var bar = window.__rapBar = { box: null, shown: null };
  var startedAt = Date.now();

  function button(className, onTap) {
    var b = document.createElement('button');
    b.type = 'button';
    b.className = className;
    // Pressed without taking the focus, so the chat field keeps its cursor.
    var keep = function (e) { e.preventDefault(); };
    b.addEventListener('pointerdown', keep);
    b.addEventListener('mousedown', keep);
    b.addEventListener('click', function (e) { e.preventDefault(); e.stopPropagation(); onTap(); });
    return b;
  }

  function render() {
    if (!bar.box) return;
    var keyboard = bar.box.children[0];
    var mic = bar.box.children[1];
    keyboard.innerHTML = state.keyboard ? ICONS.keyboardHide : ICONS.keyboard;
    keyboard.setAttribute('aria-label', state.keyboard ? labels.keyboardHide : labels.keyboardShow);
    mic.classList.toggle('rap-recording', state.mic === 'recording');
    mic.setAttribute('aria-label', state.mic === 'recording' ? labels.micStop : labels.micStart);
    if (state.mic === 'recording') {
      var dot = 8 + 8 * state.level;
      var time = Math.floor(state.seconds / 60) + ':' + ('0' + (state.seconds % 60)).slice(-2);
      mic.innerHTML = '<span style="width:' + dot + 'px;height:' + dot + 'px;border-radius:50%;background:#fff"></span>' +
        '<span style="font-variant-numeric:tabular-nums">' + time + '</span>' + ICONS.stop;
    } else if (state.mic === 'working') {
      mic.innerHTML = '<span class="rap-spin"></span>';
    } else {
      mic.innerHTML = ICONS.mic;
    }
  }

  function attach() {
    var host = document.querySelector(HOST);
    if (host && !(bar.box && host.contains(bar.box))) {
      var model = host.querySelector('button');
      var className = model ? model.className : '';
      var box = document.createElement('div');
      box.setAttribute('data-rap', 'buttons');
      // The page's icons are drawn in a softer color than its text.
      var icon = model && model.querySelector('svg');
      if (icon) box.style.color = getComputedStyle(icon).color;
      box.appendChild(button(className, function () { app.keyboard(); }));
      box.appendChild(button(className, function () { app.mic(); }));
      // The empty stretch between the page's buttons and its send button.
      var gap = Array.prototype.find.call(host.children, function (c) {
        return c.tagName === 'DIV' && /(^|\s)flex-1(\s|$)/.test(c.className) && !c.querySelector('button');
      });
      if (gap) {
        gap.style.display = 'flex';
        gap.style.justifyContent = 'center';
        gap.appendChild(box);
      } else {
        host.insertBefore(box, host.lastElementChild);
      }
      bar.box = box;
      render();
    }
    var shown = !!host;
    // The page may still be drawing its bar at first: no bar is reported only after a while.
    if (!shown && bar.shown === null && Date.now() - startedAt < 3000) {
      setTimeout(attach, 3000);
      return;
    }
    if (bar.shown !== shown) {
      bar.shown = shown;
      app.bar(shown);
    }
  }

  var queued = false;
  new MutationObserver(function () {
    if (queued) return;
    queued = true;
    requestAnimationFrame(function () { queued = false; attach(); });
  }).observe(document.body, { childList: true, subtree: true });

  bar.set = function (next) {
    for (var k in next) state[k] = next[k];
    render();
  };
  attach();
})(__LABELS__);
