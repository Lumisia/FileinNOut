import { mount, RouterLinkStub } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import IntroduceView from './IntroduceView.vue'

const auth = vi.hoisted(() => ({ token: null }))
vi.mock('@/stores/useAuthStore', () => ({ useAuthStore: () => auth }))
vi.mock('@/composables/useDialog', () => ({ useDialog: () => ({ confirm: vi.fn() }) }))
vi.mock('vue-router', () => ({ useRouter: () => ({ push: vi.fn() }) }))

describe('FileInNOut introduction', () => {
  let view
  const render = () =>
    mount(IntroduceView, {
      attachTo: document.body,
      global: { stubs: { RouterLink: RouterLinkStub, SidebarMascot: true } },
    })
  beforeEach(() => {
    auth.token = null
  })
  afterEach(() => {
    view?.unmount()
  })

  it('shows the travelling mascot, working examples and both demo links to visitors', async () => {
    view = render()
    expect(view.get('#headline').text()).toContain('파일부터 대화까지')
    expect(view.findAll('.chapter').map((item) => item.attributes('id'))).toEqual([
      'files',
      'docs',
      'talk',
    ])
    expect(
      view
        .findAllComponents(RouterLinkStub)
        .filter((link) => link.classes('demo'))
        .map((link) => link.props('to')),
    ).toEqual(['/login', '/login'])
    for (const [button, result] of [
      ['#upload', '#photo'],
      ['#send-example', '#reply'],
    ]) {
      expect(view.get(result).isVisible()).toBe(false)
      await view.get(button).trigger('click')
      expect(view.get(result).isVisible()).toBe(true)
      await view.get(button).trigger('click')
      expect(view.get(result).isVisible()).toBe(false)
    }
    await view.get('#motion').trigger('click')
    expect(view.classes()).toContain('paused')
    expect(view.get('#motion').attributes('aria-label')).toBe('움직임 켜기')
    await view.get('#motion').trigger('click')
    expect(view.classes()).toContain('travelling')
  })

  it('keeps the introduction accessible when signed in, with a direct way home', () => {
    auth.token = crypto.randomUUID()
    view = render()
    expect(
      view
        .findAllComponents(RouterLinkStub)
        .filter((link) => link.classes('demo'))
        .map((link) => link.props('to')),
    ).toEqual(['/main/home', '/main/home'])
    expect(view.get('header .demo').text()).toBe('홈으로 가기')
  })
})
