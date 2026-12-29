import { beforeEach, describe, expect, it, vi } from 'vitest'
import axios from 'axios'
import router from '@/router'

const auth = vi.hoisted(() => ({
  token: null,
  isLogin: false,
  login: vi.fn(),
  checkLogin: vi.fn(),
}))
vi.mock('@/stores/useAuthStore', () => ({ useAuthStore: () => auth }))
vi.mock('@/components/workspace/loadpost', () => ({ default: {} }))
vi.mock('@/plugins/axiosinterceptor', () => ({ api: {} }))
vi.mock('@/views/dashboard/HomeView.vue', () => ({ default: {} }))
vi.mock('@/views/MainView.vue', () => ({ default: {} }))
vi.mock('@/views/user/LoginView.vue', () => ({ default: {} }))
vi.mock('@/utils/backendUrl', () => ({ apiPath: (path) => '/fileinnout/api' + path }))
vi.mock('axios', () => ({ default: { post: vi.fn() } }))

describe('OAuth callback', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    auth.token = null
    auth.isLogin = false
    auth.login.mockImplementation((token) => {
      auth.token = token
      auth.isLogin = true
    })
  })

  it('uses the HttpOnly cookie once before restoring any old account and replaces the callback', async () => {
    axios.post.mockResolvedValueOnce({ headers: { authorization: 'Bearer local-test-token' } })
    await router.push('/login?oauth=success')
    expect(axios.post).toHaveBeenCalledTimes(1)
    expect(axios.post).toHaveBeenCalledWith(
      '/fileinnout/api/auth/reissue',
      {},
      expect.objectContaining({
        withCredentials: true,
      }),
    )
    expect(auth.checkLogin).not.toHaveBeenCalled()
    expect(auth.login).toHaveBeenCalledWith('local-test-token')
    expect(router.currentRoute.value.fullPath).toBe('/main/home')
  })

  it('returns to login on missing credentials without any retry', async () => {
    axios.post.mockResolvedValueOnce({ headers: {} })
    await router.push('/login?oauth=success')
    expect(axios.post).toHaveBeenCalledTimes(1)
    expect(auth.login).not.toHaveBeenCalled()
    expect(router.currentRoute.value.fullPath).toBe('/login?error=oauth2')
  })

  it('does not treat a token in the URL as a session', async () => {
    await router.push('/main/home?accessToken=untrusted')
    expect(auth.login).not.toHaveBeenCalled()
    expect(axios.post).not.toHaveBeenCalled()
    expect(router.currentRoute.value.fullPath).toBe('/login')
  })
})
