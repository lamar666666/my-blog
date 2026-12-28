<script setup lang="ts">
import { ref, onUnmounted } from 'vue'
import { Waves } from '@lucide/vue'

/** 海风环境音：用 Web Audio 现场合成噪声，不需要额外的音频文件。 */
const playing = ref(false)
let ctx: AudioContext | null = null
let master: GainNode | null = null
let sources: AudioScheduledSourceNode[] = []
let teardown: ReturnType<typeof setTimeout> | undefined

function noise(seconds: number, brown: boolean) {
  const rate = ctx!.sampleRate
  const buffer = ctx!.createBuffer(1, Math.floor(rate * seconds), rate)
  const data = buffer.getChannelData(0)
  let last = 0
  for (let i = 0; i < data.length; i++) {
    const white = Math.random() * 2 - 1
    if (brown) { last = (last + 0.02 * white) / 1.02; data[i] = last * 3.2 }
    else data[i] = white
  }
  return buffer
}

function start() {
  if (teardown) { clearTimeout(teardown); teardown = undefined }
  const AudioCtor = window.AudioContext || (window as unknown as { webkitAudioContext?: typeof AudioContext }).webkitAudioContext
  if (!AudioCtor) return
  ctx = new AudioCtor()
  master = ctx.createGain()
  master.gain.value = 0
  master.connect(ctx.destination)

  // 低频海浪：褐噪声 + 低通 + 很慢的潮汐起伏。
  const waves = ctx.createBufferSource()
  waves.buffer = noise(5, true); waves.loop = true
  const lowpass = ctx.createBiquadFilter()
  lowpass.type = 'lowpass'; lowpass.frequency.value = 520
  const waveGain = ctx.createGain()
  waveGain.gain.value = 0.42
  const tide = ctx.createOscillator()
  tide.frequency.value = 0.1
  const tideDepth = ctx.createGain()
  tideDepth.gain.value = 0.2
  tide.connect(tideDepth).connect(waveGain.gain)
  waves.connect(lowpass).connect(waveGain).connect(master)

  // 高处的风声：白噪声 + 带通，音量很轻。
  const wind = ctx.createBufferSource()
  wind.buffer = noise(3, false); wind.loop = true
  const bandpass = ctx.createBiquadFilter()
  bandpass.type = 'bandpass'; bandpass.frequency.value = 760; bandpass.Q.value = 0.6
  const windGain = ctx.createGain()
  windGain.gain.value = 0.035
  wind.connect(bandpass).connect(windGain).connect(master)

  waves.start(); wind.start(); tide.start()
  sources = [waves, wind, tide]
  master.gain.linearRampToValueAtTime(0.55, ctx.currentTime + 1.4)
}

function stop() {
  if (!ctx || !master) return
  const current = ctx
  master.gain.cancelScheduledValues(current.currentTime)
  master.gain.linearRampToValueAtTime(0, current.currentTime + 0.45)
  teardown = setTimeout(() => {
    for (const source of sources) { try { source.stop() } catch { /* 已经停止 */ } }
    sources = []
    try { current.close() } catch { /* 已经关闭 */ }
    if (ctx === current) { ctx = null; master = null }
  }, 600)
}

function toggle() {
  if (playing.value) { stop(); playing.value = false }
  else { start(); playing.value = true }
}
onUnmounted(() => { if (playing.value) stop() })
</script>

<template>
  <button class="ambient-toggle" :class="{ on: playing }" type="button" :aria-pressed="playing" :title="playing ? '关闭海风环境音' : '打开海风环境音'" @click="toggle">
    <Waves :size="15" /><span>{{ playing ? '海风中' : '海风' }}</span>
  </button>
</template>
