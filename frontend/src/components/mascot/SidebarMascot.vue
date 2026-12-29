<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useDocumentVisibility, useEventListener, usePreferredReducedMotion } from '@vueuse/core'
import heroImage from '@/assets/sky/hero-cloud.webp'
import cloudImage from '@/assets/images/sidebar-cloud.webp'
import { createCloudRenderer, loadCloud } from './cloudRenderer'

const props = defineProps({ active: Boolean, hero: Boolean, blink: Boolean })
const logo = ref(null)
const canvas = ref(null)
const eyes = ref(null)
const ready = ref(false)
const visibility = useDocumentVisibility()
const motion = usePreferredReducedMotion()
const enabled = computed(
  () => props.active && visibility.value === 'visible' && motion.value !== 'reduce',
)

let renderer, request, frame, lastTime, touchTimer, blinkTimer, blinkFrame
let targetX = 0,
  targetY = 0
let x = 0,
  y = 0,
  eyeX = 0,
  eyeY = 0

function draw() {
  if (renderer) renderer.draw(x, y, eyeX, eyeY)
  else if (eyes.value) eyes.value.style.translate = `${eyeX * 55}% ${eyeY * 70}%`
}

// Only the introduction blinks. Do not keep rendering frames while the eyes are still.
function scheduleBlink() {
  if (!props.blink) return
  clearTimeout(blinkTimer)
  blinkTimer = setTimeout(() => {
    const start = performance.now()
    function blink(now) {
      const t = Math.min(1, Math.max(0, (now - start) / 205))
      const openness = 1 - Math.sin(Math.PI * t) * 0.92
      if (renderer) {
        renderer.setEyeHeight(openness)
        draw()
      } else if (eyes.value) {
        eyes.value.style.scale = '1 ' + openness
      }
      if (t < 1) blinkFrame = requestAnimationFrame(blink)
      else scheduleBlink()
    }
    blinkFrame = requestAnimationFrame(blink)
  }, 3800 + Math.random() * 2600)
}

async function start3D() {
  if (request) return
  request = new AbortController()
  const { signal } = request
  try {
    const gl = canvas.value.getContext('webgl', {
      alpha: true,
      antialias: true,
      powerPreference: 'low-power',
    })
    if (!gl) return
    const mesh = await loadCloud(signal, props.hero)
    if (signal.aborted || gl.isContextLost()) return
    renderer = createCloudRenderer(gl, mesh, props.hero)
    draw()
    ready.value = true
  } catch {
    // The transparent fallback follows the same pointer even without WebGL.
    if (signal.aborted) return
    ready.value = false
  }
}

function release3D() {
  request?.abort()
  request = null
  renderer?.dispose()
  renderer = null
  ready.value = false
  draw()
}

function animate(time) {
  const dt = lastTime == null ? 1 / 60 : Math.min((time - lastTime) / 1000, 0.064)
  lastTime = time
  // The eyes lead the turn. Stop requesting frames once both have settled.
  const follow = (value, target, rate) =>
    Math.abs(target - value) < 0.002 ? target : target + (value - target) * Math.exp(-rate * dt)
  x = follow(x, targetX, 12)
  y = follow(y, targetY, 12)
  eyeX = follow(eyeX, targetX, 23)
  eyeY = follow(eyeY, targetY, 23)
  draw()
  if (x !== targetX || y !== targetY || eyeX !== targetX || eyeY !== targetY) {
    frame = requestAnimationFrame(animate)
  } else {
    frame = lastTime = null
  }
}

function lookAt(dx, dy) {
  // A corner logo needs the pointer's direction across the entire workspace.
  // Clamping each axis separately would lock almost every position to bottom-right.
  const distance = Math.hypot(dx, dy, props.hero ? 210 : 28)
  targetX = dx / distance
  targetY = dy / distance
  if (frame == null) frame = requestAnimationFrame(animate)
}

function track(event) {
  if (!enabled.value || event.isPrimary === false) return
  clearTimeout(touchTimer)
  const box = logo.value.getBoundingClientRect()
  lookAt(event.clientX - box.left - box.width / 2, event.clientY - box.top - box.height * 0.467)
}

function reset() {
  clearTimeout(touchTimer)
  if (enabled.value) lookAt(0, 0)
}

function stop() {
  clearTimeout(touchTimer)
  cancelAnimationFrame(frame)
  clearTimeout(blinkTimer)
  cancelAnimationFrame(blinkFrame)
  if (props.blink) {
    renderer?.setEyeHeight(1)
    if (eyes.value) eyes.value.style.scale = ''
  }
  frame = lastTime = null
  targetX = targetY = x = y = eyeX = eyeY = 0
}

useEventListener(window, ['pointermove', 'pointerdown'], track, { passive: true, capture: true })
useEventListener(window, 'pointerup', (event) => {
  if (enabled.value && event.pointerType === 'touch') touchTimer = setTimeout(reset, 750)
})
useEventListener(window, ['blur', 'pointercancel'], reset)
useEventListener(document.documentElement, 'pointerleave', (event) => {
  if (event.pointerType !== 'touch') reset()
})
watch(
  [enabled, canvas],
  ([active, el]) => {
    if (active && el) {
      start3D()
      scheduleBlink()
    } else {
      stop()
      draw()
    }
  },
  { flush: 'post' },
)
onBeforeUnmount(() => {
  stop()
  release3D()
})
</script>

<template>
  <span ref="logo" class="sidebar-mascot" :class="{ 'sky-hero': hero }" aria-hidden="true">
    <canvas
      v-show="ready"
      ref="canvas"
      :width="hero ? 800 : 180"
      :height="hero ? 480 : 108"
      @webglcontextlost.prevent="release3D"
      @webglcontextrestored="enabled && start3D()"
    />
    <img v-show="!ready" :src="hero ? heroImage : cloudImage" alt="" />
    <span v-show="!ready" ref="eyes" class="eyes"></span>
  </span>
</template>

<style scoped>
.sidebar-mascot {
  position: relative;
  flex: none;
  width: 3.75rem;
  height: 2.25rem;
  pointer-events: none;
  filter: drop-shadow(0 0 1px rgb(58 101 184 / 40%)) drop-shadow(0 3px 4px rgb(36 85 167 / 17%));
}
.sidebar-mascot :is(canvas, img) {
  width: 100%;
  height: 100%;
}
.eyes {
  position: absolute;
  inset: 0 0 6%;
  margin: auto;
  width: 13.33%;
  height: 11.11%;
  display: flex;
  justify-content: space-between;
}
.eyes::before,
.eyes::after {
  content: '';
  width: 37.5%;
  border-radius: 50%;
  background: linear-gradient(130deg, #55555b, #23232e);
}
.sidebar-mascot.sky-hero {
  position: absolute;
  inset: 0;
  margin: auto;
  display: block;
  width: 57%;
  height: auto;
  aspect-ratio: 5/3;
  filter: drop-shadow(0 14px 12px rgb(22 97 179 / 13%));
}
.sky-hero .eyes {
  inset: 0 0 7%;
  width: 9.6%;
  height: 8%;
}
.sky-hero .eyes::before,
.sky-hero .eyes::after {
  width: 30%;
}
</style>
