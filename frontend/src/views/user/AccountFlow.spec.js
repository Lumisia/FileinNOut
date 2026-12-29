import { mount, flushPromises } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import LoginView from './LoginView.vue'
import SignUpView from './SignUpView.vue'
import FindMember from './FindMember.vue'
import Pay from '../Pay.vue'

const { login, signup, save, push, notify } = vi.hoisted(() => ({
  login: vi.fn(),
  signup: vi.fn(),
  save: vi.fn(),
  push: vi.fn(),
  notify: vi.fn(),
}))
vi.mock('@/api/user', () => ({ default: { login, signup } }))
vi.mock('@/stores/useAuthStore', () => ({ useAuthStore: () => ({ login: save }) }))
vi.mock('@/stores/useToastStore', () => ({ useToastStore: () => ({ success: notify }) }))
vi.mock('vue-router', () => ({
  useRouter: () => ({ push }),
  useRoute: () => ({ query: {} }),
}))

const page = (component) =>
  mount(component, {
    global: {
      stubs: {
        SidebarMascot: true,
        RouterLink: { template: '<a><slot /></a>' },
      },
    },
  })
function newSignupPassword() {
  return crypto.randomUUID().slice(0, 8) + 'a1!'
}

function selectedPassword(view) {
  const value = view.get('#password').element.value
  expect(value).not.toBe('')
  return value
}

async function signupForm() {
  const password = newSignupPassword()
  const view = page(SignUpView)
  await view.get('#name').setValue('sky7')
  await view.get('#email').setValue('a@example.test')
  await view.get('#password').setValue(password)
  await view.get('#confirm').setValue(password)
  return view
}

describe('Account screens', () => {
  beforeEach(() => vi.resetAllMocks())

  it('announces invalid fields on submit even if no input has lost focus', async () => {
    const view = page(LoginView)
    await view.get('form').trigger('submit')
    expect(view.get('#email').attributes('aria-invalid')).toBe('true')
    expect(view.get('#password').attributes('aria-describedby')).toBe('password-help')
    expect(login).not.toHaveBeenCalled()
  })

  it('preserves the password across visibility changes and clears the demo choice on edits', async () => {
    const view = page(LoginView)
    const demo = view.get('[data-testid="demo-account"]')
    await demo.trigger('click')
    const password = selectedPassword(view)
    await view.get('[aria-label="비밀번호 보기"]').trigger('click')
    expect(view.get('#password').attributes('type')).toBe('text')
    expect(view.get('#password').element.value).toBe(password)
    await view.get('#password').setValue('local-test')
    expect(demo.attributes('aria-pressed')).toBe('false')
    expect(login).not.toHaveBeenCalled()
  })

  it('submits the selected demo only once, stores the returned token and opens the drive', async () => {
    let finish
    login.mockImplementation(
      () =>
        new Promise((resolve) => {
          finish = resolve
        }),
    )
    const view = page(LoginView)
    await view.findAll('[data-testid="demo-account"]')[2].trigger('click')
    const password = selectedPassword(view)
    await view.get('form').trigger('submit')
    await view.get('form').trigger('submit')
    expect(login).toHaveBeenCalledTimes(1)
    expect(login).toHaveBeenCalledWith({
      email: 'demo.viewer@fileinnout.com',
      password,
    })
    finish({ headers: { authorization: 'Bearer example' } })
    await flushPromises()
    expect(save).toHaveBeenCalledWith('example')
    expect(push).toHaveBeenCalledWith({ name: 'main' })
  })

  it('rechecks confirmation after changing a valid password', async () => {
    const view = await signupForm()
    await view.get('#password').setValue(selectedPassword(view) + '2')
    await view.get('form').trigger('submit')
    expect(view.get('#confirm').attributes('aria-invalid')).toBe('true')
    expect(signup).not.toHaveBeenCalled()
  })

  it('sends only the signup fields and keeps the verification instructions visible', async () => {
    signup.mockResolvedValue({ data: { success: true } })
    const view = await signupForm()
    const password = selectedPassword(view)
    await view.get('form').trigger('submit')
    await flushPromises()
    expect(signup).toHaveBeenCalledWith({
      name: 'sky7',
      email: 'a@example.test',
      password,
    })
    expect(view.get('.account-success').text()).toContain('인증 링크')
    expect(push).not.toHaveBeenCalled()
  })

  it('does not report success for duplicate email responses', async () => {
    signup.mockResolvedValue({ data: { success: false, code: 3003 } })
    const view = await signupForm()
    await view.get('form').trigger('submit')
    await flushPromises()
    expect(view.get('[role=alert]').text()).toContain('이미 가입한 이메일')
    expect(view.find('.account-success').exists()).toBe(false)
  })

  it('does not ask for unsupported recovery codes or payment credentials', async () => {
    const recovery = page(FindMember)
    expect(recovery.find('input').exists()).toBe(false)
    expect(recovery.text()).toContain('준비 중')
    const pay = page(Pay)
    expect(pay.find('input:not([type=checkbox])').exists()).toBe(false)
    await pay.get('form').trigger('submit')
    expect(push).not.toHaveBeenCalled()
    await pay.get('input').setValue(true)
    await pay.get('form').trigger('submit')
    expect(notify).toHaveBeenCalledTimes(1)
    expect(push).toHaveBeenCalledWith('/main')
  })
})
