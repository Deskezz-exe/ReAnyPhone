// The page side of the terminal: xterm.js on a WebSocket to server.py.
(function () {
  var token = new URLSearchParams(location.search).get('t') || '';
  var term = new Terminal({
    fontSize: 14,
    fontFamily: 'ui-monospace, "Droid Sans Mono", "Noto Sans Mono", monospace',
    cursorBlink: true,
    scrollback: 5000,
    theme: { background: '#141414' },
  });
  var fit = new FitAddon.FitAddon();
  term.loadAddon(fit);
  // Links open in the phone's browser: the app hands every address outside the phone to it.
  term.loadAddon(new WebLinksAddon.WebLinksAddon(function (event, uri) { location.href = uri; }));
  term.open(document.getElementById('screen'));

  var socket = null;
  var retry = 0;
  function send(text) {
    if (socket && socket.readyState === 1) socket.send(text);
  }
  function resize() {
    try { fit.fit(); } catch (e) { return; }
    send('r' + term.cols + ',' + term.rows);
  }
  function connect() {
    socket = new WebSocket('ws://' + location.host + '/ws?t=' + encodeURIComponent(token));
    socket.binaryType = 'arraybuffer';
    socket.onopen = function () {
      retry = 0;
      // The server starts with what the screen showed so far.
      term.reset();
      resize();
    };
    socket.onmessage = function (event) {
      term.write(typeof event.data === 'string' ? event.data : new Uint8Array(event.data));
      busy();
    };
    socket.onclose = function () {
      socket = null;
      setTimeout(connect, Math.min(5000, 500 * ++retry));
    };
  }
  term.onData(function (data) { send('i' + data); });

  // Text from the phone's keyboard. xterm.js reads it both from the input events and by comparing the
  // hidden text box before and after, and on Android both happen, so letters came twice. Here the page
  // takes that text itself, once: typed text when it is committed, a word being composed when it is done.
  // Keys with a code of their own (Enter, Backspace, arrows, a hardware keyboard) still go to xterm.js.
  var box = term.textarea;
  var composing = false;
  function own(event) {
    if (event.target !== box) return false;
    event.stopImmediatePropagation();
    return true;
  }
  function clearBox() {
    setTimeout(function () { if (!composing) box.value = ''; }, 0);
  }
  window.addEventListener('keydown', function (event) {
    // 229: the keyboard is working on text; the text arrives in the events below.
    if (event.keyCode === 229) own(event);
  }, true);
  // A plain letter is sent once, from the input event that follows it.
  window.addEventListener('keypress', function (event) {
    if (!event.ctrlKey && !event.metaKey && !event.altKey) own(event);
  }, true);
  window.addEventListener('compositionstart', function (event) {
    if (own(event)) composing = true;
  }, true);
  window.addEventListener('compositionupdate', own, true);
  window.addEventListener('compositionend', function (event) {
    if (!own(event)) return;
    composing = false;
    if (event.data) send('i' + event.data);
    clearBox();
  }, true);
  window.addEventListener('input', function (event) {
    if (!own(event) || composing || event.isComposing) return;
    if (event.inputType === 'insertText' && event.data) send('i' + event.data);
    else if (event.inputType === 'insertLineBreak') send('i\r');
    else if (event.inputType === 'deleteContentBackward') send('i\x7f');
    clearBox();
  }, true);
  window.addEventListener('resize', resize);
  new ResizeObserver(resize).observe(document.getElementById('screen'));

  // Tells the app, at most a few times a second, that the program is printing: an agent at work does.
  var lastBusy = 0;
  function busy() {
    var now = Date.now();
    if (now - lastBusy < 400) return;
    lastBusy = now;
    if (window.ReAnyPhone && window.ReAnyPhone.output) window.ReAnyPhone.output();
  }

  // Keys a phone keyboard lacks, for the app's bar under the page.
  var KEYS = {
    esc: '\x1b', tab: '\t', enter: '\r', backspace: '\x7f', 'ctrl-t': '\x14',
    up: 'A', down: 'B', right: 'C', left: 'D',
  };
  window.__terminal = {
    key: function (name) {
      var key = KEYS[name];
      if (key === undefined) return;
      if (key.length === 1 && key >= 'A' && key <= 'D') {
        key = (term.modes.applicationCursorKeysMode ? '\x1bO' : '\x1b[') + key;
      }
      send('i' + key);
    },
    // Text as if typed key by key: the agent's own menus open and filter as it comes.
    type: function (text) {
      if (text) send('i' + text);
    },
    // Text as if pasted: a program that asks for pasted text gets it in one piece, line breaks and all.
    paste: function (text) {
      term.paste(text);
    },
    // Text and then Enter, sent a moment apart so that the program sees the Enter as a key of its own.
    submit: function (text) {
      if (text) term.paste(text);
      setTimeout(function () { send('i\r'); }, text ? 250 : 0);
    },
    scrollToBottom: function () {
      term.scrollToBottom();
    },
  };
  connect();
})();
