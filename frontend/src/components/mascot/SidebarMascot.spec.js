import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import SidebarMascot from './SidebarMascot.vue'
import { createCloudRenderer, loadCloud } from './cloudRenderer'

vi.mock('./cloudRenderer', () => ({
  createCloudRenderer: vi.fn(),
  loadCloud: vi.fn(),
}))

describe('SidebarMascot', () => {
  let wrapper, context, draw, dispose, frames, time
  const move = (clientX, clientY) =>
    window.dispatchEvent(new MouseEvent('pointermove', { clientX, clientY }))

  function advance(count = 40) {
    for (let i = 0; frames.size && i < count; i++) {
      const queue = [...frames.values()]
      frames.clear()
      time += 17
      queue.forEach((run) => run(time))
    }
  }

  it('loads high precision positions and a larger canvas only for the account artwork', async () => {
    wrapper = mount(SidebarMascot, { props: { active: true, hero: true } })
    await flushPromises()
    expect(loadCloud.mock.lastCall[1]).toBe(true)
    expect(createCloudRenderer.mock.lastCall[2]).toBe(true)
    expect(wrapper.get('canvas').attributes('width')).toBe('800')
  })

  async function show() {
    wrapper = mount(SidebarMascot, { props: { active: true } })
    vi.spyOn(wrapper.element, 'getBoundingClientRect').mockReturnValue({
      left: 24,
      top: 24,
      width: 60,
      height: 36,
    })
    await flushPromises()
  }

  beforeEach(() => {
    frames = new Map()
    time = 0
    let id = 0
    vi.stubGlobal('requestAnimationFrame', (fn) => {
      frames.set(++id, fn)
      return id
    })
    vi.stubGlobal('cancelAnimationFrame', (key) => frames.delete(key))
    context = vi
      .spyOn(HTMLCanvasElement.prototype, 'getContext')
      .mockReturnValue({ isContextLost: () => false })
    draw = vi.fn()
    dispose = vi.fn()
    createCloudRenderer.mockReturnValue({ draw, dispose })
    loadCloud.mockResolvedValue(new ArrayBuffer(4))
  })

  afterEach(() => {
    wrapper?.unmount()
    vi.restoreAllMocks()
    vi.clearAllMocks()
    vi.unstubAllGlobals()
  })

  it('follows the direction across the workspace, then comes to rest on leave', async () => {
    await show()
    move(1200, 160)
    advance(1)
    const [turn, , eyes] = draw.mock.lastCall
    expect(turn).toBeGreaterThan(0)
    expect(eyes).toBeGreaterThan(turn)
    advance()
    const [right, below] = draw.mock.lastCall
    expect(right).toBeGreaterThan(below)
    move(180, 800)
    advance()
    const [near, down] = draw.mock.lastCall
    expect(near).toBeLessThan(down)
    move(2, 2)
    advance()
    expect(draw.mock.lastCall.every((value) => value < 0)).toBe(true)
    document.documentElement.dispatchEvent(new Event('pointerleave'))
    advance()
    expect(draw).toHaveBeenLastCalledWith(0, 0, 0, 0)
    expect(frames.size).toBe(0)
  })

  it('pauses when collapsed and cancels all work on unmount', async () => {
    await show()
    move(850, 200)
    await wrapper.setProps({ active: false })
    move(500, 300)
    expect(frames.size).toBe(0)
    await wrapper.setProps({ active: true })
    move(200, 650)
    expect(frames.size).toBe(1)
    wrapper.unmount()
    wrapper = null
    move(13, 40)
    expect(dispose).toHaveBeenCalledOnce()
    expect(frames.size).toBe(0)
  })

  it('lets the introduction blink and cancels its timer when paused', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] })
    try {
      const setEyeHeight = vi.fn()
      createCloudRenderer.mockReturnValue({ draw, dispose, setEyeHeight })
      wrapper = mount(SidebarMascot, { props: { active: true, hero: true, blink: true } })
      await flushPromises()
      time = performance.now()
      vi.advanceTimersByTime(6500)
      advance(18)
      expect(setEyeHeight.mock.calls.some(([height]) => height < 0.2)).toBe(true)
      await wrapper.setProps({ active: false })
      expect(setEyeHeight).toHaveBeenLastCalledWith(1)
      vi.advanceTimersByTime(7000)
      expect(frames.size).toBe(0)
    } finally {
      vi.useRealTimers()
    }
  })

  it('keeps eyes interactive without WebGL', async () => {
    context.mockReturnValue(null)
    await show()
    expect(loadCloud).not.toHaveBeenCalled()
    const eyes = wrapper.get('.eyes').element
    move(10, 30)
    advance()
    expect(parseFloat(eyes.style.translate)).toBeLessThan(0)
    window.dispatchEvent(new Event('blur'))
    advance()
    expect(parseFloat(eyes.style.translate)).toBe(0)
  })

  it('ignores a model that finishes loading after leaving the file workspace', async () => {
    let resolveModel
    loadCloud.mockReturnValueOnce(
      new Promise((resolve) => {
        resolveModel = resolve
      }),
    )
    await show()
    const [signal] = loadCloud.mock.lastCall
    wrapper.unmount()
    wrapper = null
    expect(signal.aborted).toBe(true)
    resolveModel(new ArrayBuffer(4))
    await flushPromises()
    expect(createCloudRenderer).not.toHaveBeenCalled()
  })

  it('keeps a still logo for reduced motion without loading a 3D model', async () => {
    vi.stubGlobal('matchMedia', () => Object.assign(new EventTarget(), { matches: true }))
    await show()
    move(560, 90)
    expect(context).not.toHaveBeenCalled()
    expect(frames.size).toBe(0)
    expect(wrapper.get('img').isVisible()).toBe(true)
  })
})
