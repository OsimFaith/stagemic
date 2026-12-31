const PRESETS = {
  normal: {
    name: 'Normal',
    accent: '#38bdf8',
    params: { gainDb: 1.5, gateDb: -36, hpfHz: 140, reverbWet: 0.0, reverbDecay: 0.20, bassDb: 0, trebleDb: 0, limiterOn: true }
  },
  karaoke: {
    name: 'Karaoke',
    accent: '#a855f7',
    params: { gainDb: 3.0, gateDb: -34, hpfHz: 150, reverbWet: 0.12, reverbDecay: 0.26, bassDb: 0, trebleDb: 0, limiterOn: true }
  },
  hall: {
    name: 'Big Hall',
    accent: '#ec4899',
    params: { gainDb: 3.5, gateDb: -34, hpfHz: 145, reverbWet: 0.28, reverbDecay: 0.48, bassDb: 0, trebleDb: 0, limiterOn: true }
  }
};

const STORAGE_KEY = 'stagemic_pwa_state_v1';
const CUSTOM_KEY = 'stagemic_pwa_mysound_v1';

const isIOS = /iP(hone|ad|od)/.test(navigator.userAgent) ||
  (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1);

// DOM refs
const $ = (id) => document.getElementById(id);
const micBtn = $('micBtn');
const micIconOn = $('micIconOn');
const micIconOff = $('micIconOff');
const micTitle = $('micTitle');
const micSubtitle = $('micSubtitle');
const vuCanvas = $('vuCanvas');
const vuCtx = vuCanvas.getContext('2d');
const statusDot = $('statusDot');
const deviceLabel = $('deviceLabel');
const statusSummary = $('statusSummary');
const liveQuickActions = $('liveQuickActions');
const antiHowlBtn = $('antiHowlBtn');
const stopBtn = $('stopBtn');
const noticeBanner = $('noticeBanner');
const installBtn = $('installBtn');
const volumeSlider = $('volumeSlider');
const echoSlider = $('echoSlider');
const volumeVal = $('volumeVal');
const echoVal = $('echoVal');
const ytToggleBtn = $('ytToggleBtn');
const ytPanel = $('ytPanel');
const ytForm = $('ytForm');
const ytInput = $('ytInput');
const ytFrameWrap = $('ytFrameWrap');
const ytFrame = $('ytFrame');
const fineTuneBtn = $('fineTuneBtn');
const fineTuneBackdrop = $('fineTuneBackdrop');
const closeSheetBtn = $('closeSheetBtn');
const resetBtn = $('resetBtn');
const micSelect = $('micSelect');
const bassSlider = $('bassSlider');
const trebleSlider = $('trebleSlider');
const bassVal = $('bassVal');
const trebleVal = $('trebleVal');
const gateSlider = $('gateSlider');
const hpfSlider = $('hpfSlider');
const gateVal = $('gateVal');
const hpfVal = $('hpfVal');
const wakeLockToggle = $('wakeLockToggle');
const aecToggle = $('aecToggle');
const saveMySoundBtn = $('saveMySoundBtn');
const loadMySoundBtn = $('loadMySoundBtn');
const mySoundSubtitle = $('mySoundSubtitle');
const devicePill = $('devicePill');
const presetBtns = Array.from(document.querySelectorAll('.preset-btn'));

// App state
const state = {
  runState: 'idle', // idle | warming | live | muted
  activePreset: 'karaoke',
  params: { ...PRESETS.karaoke.params },
  selectedDeviceId: '',
  keepScreenOn: true,
  aecEnabled: false,
  peakDb: -90,
  smoothLevel: 0,
  clipped: false
};

// Audio runtime
let audioCtx = null;
let micStream = null;
let sourceNode = null;
let workletNode = null;
let fadeGainNode = null;
let warmupTimer = null;
let wakeLock = null;
let deferredInstallPrompt = null;

function clamp(v, lo, hi) {
  return Math.max(lo, Math.min(hi, v));
}

function loadSavedState() {
  try {
    const raw = localStorage.getItem(STORAGE_KEY);
    if (raw) {
      const saved = JSON.parse(raw);
      if (saved.activePreset && PRESETS[saved.activePreset]) {
        state.activePreset = saved.activePreset;
      }
      if (saved.params) {
        state.params = { ...state.params, ...saved.params };
      }
      if (typeof saved.keepScreenOn === 'boolean') state.keepScreenOn = saved.keepScreenOn;
      if (typeof saved.aecEnabled === 'boolean') state.aecEnabled = saved.aecEnabled;
      if (typeof saved.selectedDeviceId === 'string') state.selectedDeviceId = saved.selectedDeviceId;
    }
  } catch {
    // Ignore storage errors
  }
}

function saveState() {
  try {
    localStorage.setItem(STORAGE_KEY, JSON.stringify({
      activePreset: state.activePreset,
      params: state.params,
      keepScreenOn: state.keepScreenOn,
      aecEnabled: state.aecEnabled,
      selectedDeviceId: state.selectedDeviceId
    }));
  } catch {
    // Ignore storage errors
  }
}

function showNotice(msg, isError = false) {
  if (!msg) {
    noticeBanner.classList.add('hidden');
    noticeBanner.textContent = '';
    return;
  }
  noticeBanner.textContent = msg;
  noticeBanner.classList.toggle('error', isError);
  noticeBanner.classList.remove('hidden');
}

function syncUI() {
  const accent = PRESETS[state.activePreset]?.accent || '#a855f7';
  document.documentElement.style.setProperty('--preset-accent', accent);

  presetBtns.forEach((btn) => {
    btn.classList.toggle('active', btn.dataset.preset === state.activePreset);
  });

  const volPct = Math.round((state.params.gainDb / 18) * 100);
  const echoPct = Math.round((state.params.reverbWet / 0.60) * 100);
  volumeSlider.value = String(clamp(volPct, 0, 100));
  echoSlider.value = String(clamp(echoPct, 0, 100));
  volumeVal.textContent = `${clamp(volPct, 0, 100)}%`;
  echoVal.textContent = `${clamp(echoPct, 0, 100)}%`;

  bassSlider.value = String(Math.round(state.params.bassDb));
  trebleSlider.value = String(Math.round(state.params.trebleDb));
  bassVal.textContent = state.params.bassDb > 0.05 ? `+${Math.round(state.params.bassDb)} dB` : `${Math.round(state.params.bassDb)} dB`;
  trebleVal.textContent = state.params.trebleDb > 0.05 ? `+${Math.round(state.params.trebleDb)} dB` : `${Math.round(state.params.trebleDb)} dB`;

  gateSlider.value = String(Math.round(state.params.gateDb));
  hpfSlider.value = String(Math.round(state.params.hpfHz));
  gateVal.textContent = `${Math.round(state.params.gateDb)} dB`;
  hpfVal.textContent = `${Math.round(state.params.hpfHz)} Hz`;

  wakeLockToggle.checked = state.keepScreenOn;
  aecToggle.checked = state.aecEnabled;

  const hasCustom = Boolean(localStorage.getItem(CUSTOM_KEY));
  loadMySoundBtn.classList.toggle('hidden', !hasCustom);
  mySoundSubtitle.textContent = hasCustom ? 'Your saved vocal mix' : 'Save your favorite sliders';

  // Mic button visual state
  micBtn.classList.remove('live', 'warming', 'muted');
  micIconOn.classList.remove('hidden');
  micIconOff.classList.add('hidden');

  const running = state.runState !== 'idle';
  liveQuickActions.classList.toggle('hidden', !running);
  statusDot.classList.toggle('live', state.runState === 'live');
  statusDot.classList.toggle('warn', state.runState === 'warming' || state.runState === 'muted');
  antiHowlBtn.classList.toggle('alert', state.clipped && state.runState === 'live');
  antiHowlBtn.textContent = state.clipped && state.runState === 'live' ? 'Cut Howl!' : 'Anti-Howl';

  if (state.runState === 'idle') {
    micTitle.textContent = 'TAP TO SING';
    micSubtitle.textContent = 'Tap once to go live';
    statusSummary.textContent = isIOS
      ? 'Keep Safari open while singing · AUX gives lowest lag'
      : 'Plug in AUX or headphones for instant sound';
    deviceLabel.textContent = 'Ready';
  } else if (state.runState === 'warming') {
    micBtn.classList.add('warming');
    micTitle.textContent = 'STARTING...';
    micSubtitle.textContent = 'Smooth fade-in';
    statusSummary.textContent = 'Warming up microphone safely...';
    deviceLabel.textContent = 'Live';
  } else if (state.runState === 'live') {
    micBtn.classList.add('live');
    micTitle.textContent = 'LIVE';
    micSubtitle.textContent = state.clipped ? 'Whoa! Slightly too loud' : 'Tap to mute';
    const srKhz = audioCtx ? `${(audioCtx.sampleRate / 1000).toFixed(1)} kHz` : '';
    statusSummary.textContent = `Live · ${srKhz} Web Audio`;
    deviceLabel.textContent = 'Live';
  } else {
    micBtn.classList.add('muted');
    micIconOn.classList.add('hidden');
    micIconOff.classList.remove('hidden');
    micTitle.textContent = 'MUTED';
    micSubtitle.textContent = 'Tap to unmute';
    statusSummary.textContent = 'Muted — tap button to sing again';
    deviceLabel.textContent = 'Muted';
  }
}

function sendParamsToWorklet() {
  if (!workletNode) return;
  workletNode.port.postMessage({
    type: 'params',
    params: {
      ...state.params,
      muted: state.runState === 'muted'
    }
  });
}

async function refreshMicDevices() {
  if (!navigator.mediaDevices?.enumerateDevices) return;
  try {
    const devices = await navigator.mediaDevices.enumerateDevices();
    const inputs = devices.filter((d) => d.kind === 'audioinput');
    const prev = state.selectedDeviceId;
    micSelect.innerHTML = '<option value="">Default Microphone</option>';
    inputs.forEach((d, idx) => {
      const opt = document.createElement('option');
      opt.value = d.deviceId;
      opt.textContent = d.label || `Microphone ${idx + 1}`;
      micSelect.appendChild(opt);
    });
    if (prev && inputs.some((d) => d.deviceId === prev)) {
      micSelect.value = prev;
    } else {
      micSelect.value = '';
    }
  } catch {
    // Ignore permission-restricted enumerate errors
  }
}

async function requestWakeLock() {
  if (!state.keepScreenOn || !('wakeLock' in navigator) || state.runState === 'idle') return;
  try {
    wakeLock = await navigator.wakeLock.request('screen');
  } catch {
    // Optional API
  }
}

function releaseWakeLock() {
  if (wakeLock) {
    wakeLock.release().catch(() => {});
    wakeLock = null;
  }
}

async function startMic() {
  if (!navigator.mediaDevices?.getUserMedia) {
    showNotice('Microphone access requires HTTPS (or localhost) and a modern browser.', true);
    return;
  }
  showNotice('');
  try {
    if (navigator.audioSession) {
      navigator.audioSession.type = 'play-and-record';
    }
  } catch {
    // Ignore unsupported Safari audioSession API
  }

  try {
    const AudioCtx = window.AudioContext || window.webkitAudioContext;
    audioCtx = new AudioCtx({ latencyHint: 'interactive' });

    if (audioCtx.state === 'suspended') {
      await audioCtx.resume();
    }

    if (!audioCtx.audioWorklet) {
      throw new Error('AudioWorklet is not supported in this browser.');
    }
    await audioCtx.audioWorklet.addModule('./dsp-worklet.js');

    const constraints = {
      audio: {
        echoCancellation: state.aecEnabled,
        noiseSuppression: state.aecEnabled,
        autoGainControl: false,
        channelCount: 1
      },
      video: false
    };
    if (state.selectedDeviceId) {
      constraints.audio.deviceId = { exact: state.selectedDeviceId };
    }

    micStream = await navigator.mediaDevices.getUserMedia(constraints);
    await refreshMicDevices();

    sourceNode = audioCtx.createMediaStreamSource(micStream);
    workletNode = new AudioWorkletNode(audioCtx, 'stagemic-dsp', {
      numberOfInputs: 1,
      numberOfOutputs: 1,
      outputChannelCount: [2]
    });
    fadeGainNode = audioCtx.createGain();
    const now = audioCtx.currentTime;
    fadeGainNode.gain.setValueAtTime(0.0001, now);
    fadeGainNode.gain.linearRampToValueAtTime(1.0, now + 1.5);

    workletNode.port.onmessage = (event) => {
      const msg = event.data;
      if (msg?.type === 'telemetry') {
        state.peakDb = msg.peakDb;
        const wasClipped = state.clipped;
        state.clipped = Boolean(msg.clipped);
        if (wasClipped !== state.clipped && state.runState === 'live') {
          syncUI();
        }
      }
    };

    sourceNode.connect(workletNode);
    workletNode.connect(fadeGainNode);
    fadeGainNode.connect(audioCtx.destination);

    audioCtx.onstatechange = () => {
      if (audioCtx && audioCtx.state === 'suspended' && state.runState !== 'idle') {
        showNotice('Audio paused by browser — tap the button to resume.');
      }
    };

    state.runState = 'warming';
    sendParamsToWorklet();
    syncUI();
    await requestWakeLock();

    clearTimeout(warmupTimer);
    warmupTimer = setTimeout(() => {
      if (state.runState === 'warming') {
        state.runState = 'live';
        syncUI();
      }
    }, 1500);

    if (isIOS) {
      showNotice('Tip: on iPhone, keep StageMic open (use Karaoke Video below for lyrics). If Bluetooth switches audio, unplug/reconnect or tap Stop → Start.');
    }
  } catch (err) {
    stopMic();
    showNotice(`Couldn't start mic: ${err?.message || 'permission denied'}`, true);
  }
}

function stopMic() {
  clearTimeout(warmupTimer);
  warmupTimer = null;
  releaseWakeLock();

  try { sourceNode?.disconnect(); } catch {}
  try { workletNode?.disconnect(); } catch {}
  try { fadeGainNode?.disconnect(); } catch {}
  if (micStream) {
    micStream.getTracks().forEach((t) => t.stop());
  }
  if (audioCtx) {
    audioCtx.onstatechange = null;
    audioCtx.close().catch(() => {});
  }
  sourceNode = null;
  workletNode = null;
  fadeGainNode = null;
  micStream = null;
  audioCtx = null;

  state.runState = 'idle';
  state.peakDb = -90;
  state.clipped = false;
  syncUI();
}

function onPrimaryTap() {
  if (state.runState === 'idle') {
    startMic();
    return;
  }
  if (audioCtx && audioCtx.state === 'suspended') {
    audioCtx.resume().catch(() => {});
    showNotice('');
    return;
  }
  if (state.runState === 'muted') {
    state.runState = 'live';
  } else {
    state.runState = 'muted';
  }
  sendParamsToWorklet();
  syncUI();
}

function applyPreset(key) {
  const preset = PRESETS[key];
  if (!preset) return;
  state.activePreset = key;
  state.params = { ...preset.params };
  saveState();
  sendParamsToWorklet();
  syncUI();
}

function triggerAntiHowl() {
  state.params = {
    ...state.params,
    gainDb: Math.max(0, state.params.gainDb - 6),
    gateDb: Math.min(-24, state.params.gateDb + 6),
    hpfHz: Math.min(200, state.params.hpfHz + 20),
    bassDb: Math.max(-8, state.params.bassDb - 2),
    limiterOn: true
  };
  saveState();
  sendParamsToWorklet();
  syncUI();
  showNotice('Anti-Howl applied — lowered gain and tightened rumble filter.');
}

function extractYouTubeId(input) {
  const trimmed = (input || '').trim();
  if (/^[a-zA-Z0-9_-]{11}$/.test(trimmed)) return trimmed;
  try {
    const url = new URL(trimmed);
    if (url.hostname.includes('youtu.be')) {
      return url.pathname.replace('/', '').slice(0, 11);
    }
    const v = url.searchParams.get('v');
    if (v && v.length >= 11) return v.slice(0, 11);
    const match = url.pathname.match(/\/(?:embed|shorts|live)\/([a-zA-Z0-9_-]{11})/);
    if (match) return match[1];
  } catch {
    return null;
  }
  return null;
}

// 60 fps Canvas Radial VU Meter
function drawVuMeter() {
  const w = vuCanvas.width;
  const h = vuCanvas.height;
  const cx = w / 2;
  const cy = h / 2;
  const baseR = 208;
  const target = state.runState === 'live' || state.runState === 'warming'
    ? clamp((state.peakDb + 60) / 60, 0, 1)
    : 0;
  state.smoothLevel += (target - state.smoothLevel) * 0.22;

  vuCtx.clearRect(0, 0, w, h);

  let ringColor = PRESETS[state.activePreset]?.accent || '#a855f7';
  if (state.runState === 'muted') ringColor = '#f43f5e';
  else if (state.runState === 'warming') ringColor = '#f59e0b';
  else if (state.runState === 'live' && state.clipped) ringColor = '#f43f5e';
  else if (state.runState === 'live' && state.smoothLevel > 0.75) ringColor = '#f59e0b';
  else if (state.runState === 'live') ringColor = '#10b981';

  // Ambient glow halo
  const haloAlpha = state.runState === 'live' ? 0.14 + state.smoothLevel * 0.24 : 0.11;
  const haloR = baseR + 26 + state.smoothLevel * 18;
  const grad = vuCtx.createRadialGradient(cx, cy, baseR * 0.5, cx, cy, haloR);
  grad.addColorStop(0, ringColor + Math.round(haloAlpha * 255).toString(16).padStart(2, '0'));
  grad.addColorStop(1, 'rgba(0,0,0,0)');
  vuCtx.fillStyle = grad;
  vuCtx.beginPath();
  vuCtx.arc(cx, cy, haloR, 0, Math.PI * 2);
  vuCtx.fill();

  // Track ring
  vuCtx.strokeStyle = 'rgba(40, 49, 72, 0.65)';
  vuCtx.lineWidth = 18;
  vuCtx.beginPath();
  vuCtx.arc(cx, cy, baseR, 0, Math.PI * 2);
  vuCtx.stroke();

  // Active sweep arc
  const start = -Math.PI / 2;
  let sweep = Math.PI * 2;
  if (state.runState === 'live') {
    sweep = (0.08 + state.smoothLevel * 0.92) * Math.PI * 2;
  } else if (state.runState === 'warming') {
    sweep = (120 / 360) * Math.PI * 2;
  }
  vuCtx.strokeStyle = ringColor;
  vuCtx.globalAlpha = state.runState === 'idle' ? 0.35 : 0.96;
  vuCtx.lineWidth = 18;
  vuCtx.lineCap = 'round';
  vuCtx.beginPath();
  vuCtx.arc(cx, cy, baseR, start, start + sweep);
  vuCtx.stroke();
  vuCtx.globalAlpha = 1;

  requestAnimationFrame(drawVuMeter);
}

// Event bindings
micBtn.addEventListener('click', onPrimaryTap);
stopBtn.addEventListener('click', stopMic);
antiHowlBtn.addEventListener('click', triggerAntiHowl);
noticeBanner.addEventListener('click', () => showNotice(''));
devicePill.addEventListener('click', () => fineTuneBackdrop.classList.remove('hidden'));
fineTuneBtn.addEventListener('click', () => {
  refreshMicDevices();
  fineTuneBackdrop.classList.remove('hidden');
});
closeSheetBtn.addEventListener('click', () => fineTuneBackdrop.classList.add('hidden'));
fineTuneBackdrop.addEventListener('click', (e) => {
  if (e.target === fineTuneBackdrop) fineTuneBackdrop.classList.add('hidden');
});

presetBtns.forEach((btn) => {
  btn.addEventListener('click', () => applyPreset(btn.dataset.preset));
});

volumeSlider.addEventListener('input', () => {
  state.params.gainDb = (Number(volumeSlider.value) / 100) * 18;
  saveState();
  sendParamsToWorklet();
  syncUI();
});

echoSlider.addEventListener('input', () => {
  state.params.reverbWet = (Number(echoSlider.value) / 100) * 0.60;
  saveState();
  sendParamsToWorklet();
  syncUI();
});

bassSlider.addEventListener('input', () => {
  state.params.bassDb = Number(bassSlider.value);
  saveState();
  sendParamsToWorklet();
  syncUI();
});

trebleSlider.addEventListener('input', () => {
  state.params.trebleDb = Number(trebleSlider.value);
  saveState();
  sendParamsToWorklet();
  syncUI();
});

gateSlider.addEventListener('input', () => {
  state.params.gateDb = Number(gateSlider.value);
  saveState();
  sendParamsToWorklet();
  syncUI();
});

hpfSlider.addEventListener('input', () => {
  state.params.hpfHz = Number(hpfSlider.value);
  saveState();
  sendParamsToWorklet();
  syncUI();
});

micSelect.addEventListener('change', () => {
  state.selectedDeviceId = micSelect.value;
  saveState();
  if (state.runState !== 'idle') {
    stopMic();
    startMic();
  }
});

wakeLockToggle.addEventListener('change', () => {
  state.keepScreenOn = wakeLockToggle.checked;
  saveState();
  if (state.keepScreenOn) requestWakeLock();
  else releaseWakeLock();
});

aecToggle.addEventListener('change', () => {
  state.aecEnabled = aecToggle.checked;
  saveState();
  if (state.runState !== 'idle') {
    stopMic();
    startMic();
  }
});

resetBtn.addEventListener('click', () => {
  state.activePreset = 'karaoke';
  state.params = { ...PRESETS.karaoke.params };
  state.keepScreenOn = true;
  state.aecEnabled = false;
  saveState();
  sendParamsToWorklet();
  syncUI();
  showNotice('Reset to clean Karaoke defaults.');
});

saveMySoundBtn.addEventListener('click', () => {
  try {
    localStorage.setItem(CUSTOM_KEY, JSON.stringify(state.params));
    syncUI();
    showNotice('Saved current mix as My Sound.');
  } catch {}
});

loadMySoundBtn.addEventListener('click', () => {
  try {
    const raw = localStorage.getItem(CUSTOM_KEY);
    if (!raw) return;
    state.params = { ...state.params, ...JSON.parse(raw) };
    saveState();
    sendParamsToWorklet();
    syncUI();
    showNotice('Loaded My Sound.');
  } catch {}
});

ytToggleBtn.addEventListener('click', () => {
  ytPanel.classList.toggle('hidden');
});

ytForm.addEventListener('submit', (e) => {
  e.preventDefault();
  const id = extractYouTubeId(ytInput.value);
  if (!id) {
    showNotice('Paste a valid YouTube link (e.g. https://youtu.be/... or watch?v=...).', true);
    return;
  }
  ytFrame.src = `https://www.youtube-nocookie.com/embed/${id}?playsinline=1&rel=0`;
  ytFrameWrap.classList.remove('hidden');
  showNotice('');
});

document.addEventListener('visibilitychange', () => {
  if (!document.hidden && state.runState !== 'idle') {
    requestWakeLock();
    if (audioCtx && audioCtx.state === 'suspended') {
      showNotice('Mic paused while tab was hidden — tap the mic button to resume.');
    }
  }
});

if (navigator.mediaDevices?.addEventListener) {
  navigator.mediaDevices.addEventListener('devicechange', refreshMicDevices);
}

// PWA Install prompt
window.addEventListener('beforeinstallprompt', (event) => {
  event.preventDefault();
  deferredInstallPrompt = event;
  installBtn.classList.remove('hidden');
});

installBtn.addEventListener('click', async () => {
  if (!deferredInstallPrompt) return;
  deferredInstallPrompt.prompt();
  await deferredInstallPrompt.userChoice;
  deferredInstallPrompt = null;
  installBtn.classList.add('hidden');
});

if ('serviceWorker' in navigator) {
  window.addEventListener('load', () => {
    navigator.serviceWorker.register('./sw.js').catch(() => {});
  });
}

// Init
loadSavedState();
syncUI();
refreshMicDevices();
requestAnimationFrame(drawVuMeter);
