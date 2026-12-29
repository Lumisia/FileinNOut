import { onMounted, onBeforeUnmount, watch } from 'vue'
import { enableIcons } from './introIcons'

const clamp = (v, a = 0, b = 1) => Math.min(b, Math.max(a, v))

// The hero stays mounted above the story. Its start and end slots reserve layout space.
export function useIntroMotion(page, stopped) {
  let dispose
  onMounted(() => {
    const root = page.value
    const find = (selector) => root.querySelector(selector)
    const main = find('main'),
      subject = find('.subject'),
      origin = find('.origin')
    const rail = find('.rail'),
      story = find('.story'),
      finish = find('.outro img'),
      hint = find('.down')
    const dots = Array.from(story.querySelectorAll('.node'))
    const controller = new AbortController()
    const { signal } = controller
    const stopIcons = enableIcons(root, signal, () => stopped.value)
    let frame = 0

    function ease(f) {
      const t = clamp(f)
      return t * t * (3 - 2 * t)
    }
    const mix = (a, b, t) => a + (b - a) * t
    const cx = (r) => r.left + r.width / 2,
      cy = (r) => r.top + r.height / 2
    function layout() {
      const paused = stopped.value
      const home = origin.getBoundingClientRect(),
        end = finish.getBoundingClientRect()
      const line = rail.getBoundingClientRect(),
        base = main.getBoundingClientRect()
      if (!home.width || !line.height) return
      const mobile = window.innerWidth <= 760
      const gap = mobile
        ? 2 * (cx(line) - story.getBoundingClientRect().left)
        : parseFloat(getComputedStyle(dots[0].parentElement).columnGap)
      // Use document coordinates. A tall viewport can run out of scroll before
      // the end slot reaches the middle of the screen. Land before that limit.
      const max = Math.max(
        0,
        (document.scrollingElement || document.documentElement).scrollHeight - innerHeight,
      )
      const scroll = clamp(scrollY, 0, max)
      const top = line.top + scrollY,
        landing = cy(end) + scrollY
      const reach = Math.max(1, Math.min(max - 1, landing - innerHeight * 0.49))
      const entry = clamp(top - innerHeight * 0.49, 1, reach * 0.68)
      const approach = clamp(scroll / Math.max(1, entry))
      const travel = clamp((scroll - entry) / Math.max(1, reach - entry))
      const pathY =
        max > 0 && scroll >= max - 1
          ? landing
          : scroll < entry
            ? mix(cy(home) + scrollY, top, approach)
            : mix(top, landing, travel)
      const amount = clamp((pathY - top) / line.height)
      const active = dots.map((dot) => cy(dot.getBoundingClientRect()) + scrollY <= pathY)
      const laneWidth = mobile ? gap : Math.min(204, gap * 0.94)
      const depart = ease((approach - 0.04) / 0.76)
      const land = ease(
        (pathY - (mobile ? top + line.height : landing - 175)) /
          (mobile ? landing - top - line.height : 175),
      )
      // Move to the mobile gutter only after clearing the floating feature icons.
      const x = paused
        ? cx(home)
        : mix(mix(cx(home), cx(line), ease((approach - 0.38) / 0.62)), cx(end), land)
      const y = paused ? cy(home) : pathY - scrollY
      const w = paused ? home.width : mix(mix(home.width, laneWidth, depart), end.width, land)
      const h = (w * home.height) / home.width
      const rect = { left: x - w / 2, top: y - h / 2 }
      subject.style.width = home.width + 'px'
      subject.style.transform =
        'translate3d(' +
        (rect.left - base.left) +
        'px,' +
        (rect.top - base.top) +
        'px,0) scale(' +
        w / home.width +
        ')'
      subject.style.setProperty('--shade', paused ? 0 : depart * 0.19)
      const fade = paused ? 1 : 1 - ease((approach - 0.04) / 0.27)
      hint.style.setProperty('--hint', fade)
      hint.style.pointerEvents = fade < 0.1 ? 'none' : ''
      story.style.setProperty('--progress', amount)
      dots.forEach((dot, i) => dot.parentElement.classList.toggle('active', active[i]))
    }

    function update() {
      if (!frame && !signal.aborted)
        frame = requestAnimationFrame(() => {
          frame = 0
          layout()
        })
    }
    const observer = window.ResizeObserver ? new ResizeObserver(update) : null
    for (const el of [origin, story, main]) observer?.observe(el)
    for (const event of ['scroll', 'resize', 'pageshow'])
      window.addEventListener(event, update, { passive: true, signal })
    document.fonts?.ready.then(update)
    const unwatch = watch(
      stopped,
      (paused) => {
        if (paused) stopIcons()
        layout()
      },
      { flush: 'post' },
    )
    dispose = () => {
      controller.abort()
      unwatch()
      observer?.disconnect()
      cancelAnimationFrame(frame)
      stopIcons()
    }
    layout()
  })
  onBeforeUnmount(() => dispose?.())
}
