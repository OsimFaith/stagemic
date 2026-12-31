/**
 * StageMic Real-Time AudioWorklet DSP Processor
 * Direct 1:1 port of dsp_core/src/DspChain.cpp (runs off the main UI thread).
 * Chain: Input sanitize -> HPF -> Noise Gate -> Smoothed Gain
 *        -> Bass/Treble Shelving EQ -> 3-Comb Karaoke Reverb
 *        -> 7.5 kHz Anti-Hiss LPF -> C1-Smooth Soft Limiter
 */
const MIN_DB = -90.0;
const LIMITER_KNEE = 0.50;
const LIMITER_CEILING = 0.92;
const ANTI_HISS_LPF_HZ = 7500.0;
const BASS_SHELF_HZ = 250.0;
const TREBLE_SHELF_HZ = 4000.0;
const CLOSED_GATE_FLOOR = 0.015; // -36 dB

function clamp(v, lo, hi) {
  return v < lo ? lo : v > hi ? hi : v;
}

function dbToLinear(db) {
  return Math.pow(10, db / 20);
}

function linearToDb(lin) {
  if (lin <= 0.0000316) return MIN_DB;
  return clamp(20 * Math.log10(lin), MIN_DB, 0);
}

class CombFilter {
  constructor(size) {
    this.buf = new Float32Array(Math.max(64, size | 0));
    this.idx = 0;
    this.lpState = 0;
  }

  process(x, feedback, damp) {
    const delayed = this.buf[this.idx];
    this.lpState = delayed * (1 - damp) + this.lpState * damp;
    this.buf[this.idx] = x + this.lpState * feedback;
    this.idx += 1;
    if (this.idx >= this.buf.length) this.idx = 0;
    return delayed;
  }

  clear() {
    this.buf.fill(0);
    this.idx = 0;
    this.lpState = 0;
  }
}

class Biquad {
  constructor() {
    this.b0 = 1; this.b1 = 0; this.b2 = 0;
    this.a1 = 0; this.a2 = 0;
    this.z1 = 0; this.z2 = 0;
  }

  process(x) {
    const y = this.b0 * x + this.z1;
    this.z1 = this.b1 * x - this.a1 * y + this.z2;
    this.z2 = this.b2 * x - this.a2 * y;
    return y;
  }

  bypass() {
    this.b0 = 1; this.b1 = 0; this.b2 = 0;
    this.a1 = 0; this.a2 = 0;
  }

  clear() {
    this.z1 = 0;
    this.z2 = 0;
  }
}

class StageMicDspProcessor extends AudioWorkletProcessor {
  constructor() {
    super();
    this.sr = sampleRate > 8000 ? sampleRate : 48000;

    // Default matches StageMic clean KARAOKE preset
    this.params = {
      gainDb: 3.0,
      gateDb: -34.0,
      hpfHz: 150.0,
      reverbWet: 0.12,
      reverbDecay: 0.26,
      bassDb: 0.0,
      trebleDb: 0.0,
      limiterOn: true,
      muted: false
    };

    this.currentGain = dbToLinear(this.params.gainDb);
    this.hpfPrevX = 0;
    this.hpfPrevY = 0;
    this.lpfState = 0;
    this.gateEnv = 0;
    this.gateGain = 1;

    this.gateAttackCoeff = Math.exp(-1 / (this.sr * 0.004));
    this.gateReleaseCoeff = Math.exp(-1 / (this.sr * 0.090));

    const lpfRc = 1 / (2 * Math.PI * ANTI_HISS_LPF_HZ);
    const dt = 1 / this.sr;
    this.lpfAlpha = clamp(dt / (lpfRc + dt), 0, 1);

    this.combs = [
      new CombFilter(this.sr * 0.0297),
      new CombFilter(this.sr * 0.0413),
      new CombFilter(this.sr * 0.0571)
    ];

    this.bassShelf = new Biquad();
    this.trebleShelf = new Biquad();
    this.updateHpfCoeff(this.params.hpfHz);
    this.updateLowShelf(this.params.bassDb);
    this.updateHighShelf(this.params.trebleDb);

    // Telemetry (~30 fps updates)
    this.peakHold = 0;
    this.rmsAccum = 0;
    this.rmsCount = 0;
    this.clipFrames = 0;
    this.framesSincePost = 0;
    this.postInterval = Math.max(256, Math.round(this.sr / 30));

    this.port.onmessage = (event) => {
      const msg = event.data;
      if (!msg) return;
      if (msg.type === 'params') {
        this.applyParams(msg.params);
      } else if (msg.type === 'reset') {
        this.resetState();
      }
    };
  }

  applyParams(next) {
    if (!next) return;
    if (typeof next.gainDb === 'number') this.params.gainDb = clamp(next.gainDb, 0, 18);
    if (typeof next.gateDb === 'number') this.params.gateDb = clamp(next.gateDb, -60, -18);
    if (typeof next.hpfHz === 'number') {
      const hz = clamp(next.hpfHz, 60, 200);
      if (Math.abs(hz - this.params.hpfHz) > 0.5) {
        this.params.hpfHz = hz;
        this.updateHpfCoeff(hz);
      }
    }
    if (typeof next.reverbWet === 'number') this.params.reverbWet = clamp(next.reverbWet, 0, 0.65);
    if (typeof next.reverbDecay === 'number') this.params.reverbDecay = clamp(next.reverbDecay, 0.1, 0.75);
    if (typeof next.bassDb === 'number') {
      const g = clamp(next.bassDb, -8, 8);
      if (Math.abs(g - this.params.bassDb) > 0.05) {
        this.params.bassDb = g;
        this.updateLowShelf(g);
      }
    }
    if (typeof next.trebleDb === 'number') {
      const g = clamp(next.trebleDb, -8, 8);
      if (Math.abs(g - this.params.trebleDb) > 0.05) {
        this.params.trebleDb = g;
        this.updateHighShelf(g);
      }
    }
    if (typeof next.limiterOn === 'boolean') this.params.limiterOn = next.limiterOn;
    if (typeof next.muted === 'boolean') this.params.muted = next.muted;
  }

  resetState() {
    this.hpfPrevX = 0;
    this.hpfPrevY = 0;
    this.lpfState = 0;
    this.gateEnv = 0;
    this.gateGain = 1;
    this.bassShelf.clear();
    this.trebleShelf.clear();
    for (const c of this.combs) c.clear();
  }

  updateHpfCoeff(fc) {
    const clamped = clamp(fc, 40, 300);
    const rc = 1 / (2 * Math.PI * clamped);
    const dt = 1 / this.sr;
    this.hpfAlpha = rc / (rc + dt);
  }

  updateLowShelf(gainDb) {
    if (Math.abs(gainDb) < 0.05) {
      this.bassShelf.bypass();
      return;
    }
    const A = Math.pow(10, gainDb / 40);
    const w0 = (2 * Math.PI * BASS_SHELF_HZ) / this.sr;
    const cosw = Math.cos(w0);
    const sinw = Math.sin(w0);
    const alpha = sinw * 0.70710678;
    const beta = 2 * Math.sqrt(A) * alpha;
    const a0 = (A + 1) + (A - 1) * cosw + beta;
    const inv = 1 / a0;
    this.bassShelf.b0 = A * ((A + 1) - (A - 1) * cosw + beta) * inv;
    this.bassShelf.b1 = 2 * A * ((A - 1) - (A + 1) * cosw) * inv;
    this.bassShelf.b2 = A * ((A + 1) - (A - 1) * cosw - beta) * inv;
    this.bassShelf.a1 = -2 * ((A - 1) + (A + 1) * cosw) * inv;
    this.bassShelf.a2 = ((A + 1) + (A - 1) * cosw - beta) * inv;
  }

  updateHighShelf(gainDb) {
    if (Math.abs(gainDb) < 0.05) {
      this.trebleShelf.bypass();
      return;
    }
    const A = Math.pow(10, gainDb / 40);
    const w0 = (2 * Math.PI * TREBLE_SHELF_HZ) / this.sr;
    const cosw = Math.cos(w0);
    const sinw = Math.sin(w0);
    const alpha = sinw * 0.70710678;
    const beta = 2 * Math.sqrt(A) * alpha;
    const a0 = (A + 1) - (A - 1) * cosw + beta;
    const inv = 1 / a0;
    this.trebleShelf.b0 = A * ((A + 1) + (A - 1) * cosw + beta) * inv;
    this.trebleShelf.b1 = -2 * A * ((A - 1) + (A + 1) * cosw) * inv;
    this.trebleShelf.b2 = A * ((A + 1) + (A - 1) * cosw - beta) * inv;
    this.trebleShelf.a1 = 2 * ((A - 1) - (A + 1) * cosw) * inv;
    this.trebleShelf.a2 = ((A + 1) - (A - 1) * cosw - beta) * inv;
  }

  process(inputs, outputs) {
    const output = outputs[0];
    if (!output || output.length === 0) return true;
    const outL = output[0];
    const outR = output.length > 1 ? output[1] : null;
    const inCh = inputs[0] && inputs[0][0] ? inputs[0][0] : null;
    const frames = outL.length;

    if (this.params.muted || !inCh) {
      outL.fill(0);
      if (outR) outR.fill(0);
      this.framesSincePost += frames;
      if (this.framesSincePost >= this.postInterval) {
        this.framesSincePost = 0;
        this.port.postMessage({ type: 'telemetry', peakDb: MIN_DB, rmsDb: MIN_DB, clipped: false });
      }
      return true;
    }

    const targetGain = dbToLinear(this.params.gainDb);
    const gateThresh = dbToLinear(this.params.gateDb);
    const reverbWet = this.params.reverbWet;
    const feedback = clamp(this.params.reverbDecay, 0.1, 0.78);
    const useBass = Math.abs(this.params.bassDb) >= 0.05;
    const useTreble = Math.abs(this.params.trebleDb) >= 0.05;
    const limiterOn = this.params.limiterOn;

    for (let i = 0; i < frames; i += 1) {
      let raw = inCh[i];
      if (!Number.isFinite(raw)) raw = 0;

      // 1. High-Pass Filter
      const hpfOut = this.hpfAlpha * (this.hpfPrevY + raw - this.hpfPrevX);
      this.hpfPrevX = raw;
      this.hpfPrevY = hpfOut;

      // 2. Smooth Noise Gate
      const absHpf = Math.abs(hpfOut);
      if (absHpf > this.gateEnv) {
        this.gateEnv = this.gateAttackCoeff * this.gateEnv + (1 - this.gateAttackCoeff) * absHpf;
      } else {
        this.gateEnv = this.gateReleaseCoeff * this.gateEnv + (1 - this.gateReleaseCoeff) * absHpf;
      }
      const desiredGate = this.gateEnv >= gateThresh ? 1 : CLOSED_GATE_FLOOR;
      const gCoeff = desiredGate > this.gateGain ? this.gateAttackCoeff : this.gateReleaseCoeff;
      this.gateGain = gCoeff * this.gateGain + (1 - gCoeff) * desiredGate;

      // 3. Smoothed Gain + Bass/Treble EQ
      this.currentGain += (targetGain - this.currentGain) * 0.01;
      let eqOut = hpfOut * this.gateGain * this.currentGain;
      if (useBass) eqOut = this.bassShelf.process(eqOut);
      if (useTreble) eqOut = this.trebleShelf.process(eqOut);

      // 4. Parallel Comb Karaoke Echo/Reverb
      let wet = 0;
      if (reverbWet > 0.001) {
        const c0 = this.combs[0].process(eqOut, feedback, 0.35);
        const c1 = this.combs[1].process(eqOut, feedback * 0.96, 0.40);
        const c2 = this.combs[2].process(eqOut, feedback * 0.92, 0.45);
        wet = (c0 + c1 + c2) * 0.3333;
      }
      let mixed = eqOut * (1 - reverbWet * 0.35) + wet * reverbWet;

      // 5. Gentle 7.5 kHz Anti-Hiss LPF
      this.lpfState += this.lpfAlpha * (mixed - this.lpfState);
      mixed = this.lpfState;

      // 6. Continuous C1-Smooth Soft Limiter
      if (limiterOn) {
        const absMix = Math.abs(mixed);
        if (absMix > LIMITER_KNEE) {
          const sign = mixed >= 0 ? 1 : -1;
          const span = LIMITER_CEILING - LIMITER_KNEE;
          mixed = sign * (LIMITER_KNEE + span * Math.tanh((absMix - LIMITER_KNEE) / span));
          if (absMix > 0.98) this.clipFrames += 1;
        }
      }

      if (!Number.isFinite(mixed)) mixed = 0;
      outL[i] = mixed;
      if (outR) outR[i] = mixed;

      const absOut = Math.abs(mixed);
      if (absOut > this.peakHold) this.peakHold = absOut;
      this.rmsAccum += mixed * mixed;
      this.rmsCount += 1;
    }

    this.framesSincePost += frames;
    if (this.framesSincePost >= this.postInterval) {
      const rms = this.rmsCount > 0 ? Math.sqrt(this.rmsAccum / this.rmsCount) : 0;
      this.port.postMessage({
        type: 'telemetry',
        peakDb: linearToDb(this.peakHold),
        rmsDb: linearToDb(rms),
        clipped: this.clipFrames > 8
      });
      this.peakHold = 0;
      this.rmsAccum = 0;
      this.rmsCount = 0;
      this.clipFrames = 0;
      this.framesSincePost = 0;
    }

    return true;
  }
}

registerProcessor('stagemic-dsp', StageMicDspProcessor);
