import { mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import LoginView from './LoginView.vue'

const { login, route } = vi.hoisted(() => ({ login: vi.fn(), route: { query: {} } }))

vi.mock('@/api/user', () => ({
  default: { login },
}))

vi.mock('@/stores/useAuthStore', () => ({
  useAuthStore: () => ({ login: vi.fn() }),
}))

vi.mock('@/stores/useToastStore', () => ({
  useToastStore: () => ({ error: vi.fn() }),
}))

vi.mock('vue-router', () => ({
  useRoute: () => route,
  useRouter: () => ({ push: vi.fn() }),
}))

vi.mock('@/utils/backendUrl', () => ({
  apiPath: (path) => 'https://api.lumisia.dev/fileinnout/api' + path,
}))

const mountLogin = () =>
  mount(LoginView, {
    global: {
      stubs: {
        SidebarMascot: true,
        RouterLink: {
          template: '<a><slot /></a>',
        },
      },
    },
  })

describe('LoginView public demo accounts', () => {
  beforeEach(() => {
    login.mockReset()
    route.query = {}
  })

  it('shows three accounts with identity and both permission levels', () => {
    const wrapper = mountLogin()
    const options = wrapper.findAll('[data-testid="demo-account"]')

    expect(options).toHaveLength(3)
    expect(wrapper.text()).toContain('표시 이름')
    expect(wrapper.text()).toContain('이메일')
    expect(wrapper.text()).toContain('전역 권한')
    expect(wrapper.text()).toContain('워크스페이스 권한')
    expect(wrapper.text()).toContain('Demo 관리자')
    expect(wrapper.text()).toContain('demo.editor@fileinnout.com')
    expect(wrapper.text()).toContain('ROLE_USER')
    expect(wrapper.text()).toContain('READ')
    expect(wrapper.text()).not.toContain('ROLE_ADMIN')
  })

  it('fills the form without logging in when an account is selected', async () => {
    const wrapper = mountLogin()
    const editor = wrapper.findAll('[data-testid="demo-account"]')[1]

    await editor.trigger('click')

    expect(wrapper.get('input[type="email"]').element.value).toBe('demo.editor@fileinnout.com')
    expect(wrapper.get('input[type="password"]').element.value).toBe('Demo1234!')
    expect(editor.attributes('aria-pressed')).toBe('true')
    expect(login).not.toHaveBeenCalled()
  })

  it('starts Google at the configured API and keeps Naver available and Kakao disabled', () => {
    const wrapper = mountLogin()

    expect(wrapper.get('a[data-testid="oauth-google"]').attributes('href')).toBe(
      'https://api.lumisia.dev/fileinnout/api/oauth2/authorization/google',
    )
    expect(wrapper.get('[data-testid="oauth-kakao"]').attributes('disabled')).toBeDefined()
    expect(wrapper.get('[data-testid="oauth-naver"]').attributes('disabled')).toBeUndefined()
  })

  it.each([
    ['oauth2', '소셜 로그인을 완료하지 못했어요'],
    ['oauth2_account_conflict', '처음 가입한 방법으로 로그인해 주세요'],
  ])('explains %s without rendering provider error details', (error, message) => {
    route.query = { error, error_description: 'private-provider-details' }
    const wrapper = mountLogin()
    expect(wrapper.get('[role="alert"]').text()).toContain(message)
    expect(wrapper.text()).not.toContain('private-provider-details')
  })
})
