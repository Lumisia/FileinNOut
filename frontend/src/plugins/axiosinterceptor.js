import axios from 'axios'
import { useAuthStore } from '@/stores/useAuthStore'
import { API_BASE_URL } from '@/utils/backendUrl'
import { REQUEST_TIMEOUT_HEADER, isApiRequest, requestTimeoutHeaderValue } from '@/utils/idempotentWrite'
import { REFRESH_TIMEOUT_MS, createSingleFlight, isRefreshRejected, mayReplayAs } from '@/utils/tokenRefresh'

export const api = axios.create({
  baseURL: API_BASE_URL,
  withCredentials: true,
  timeout: 5000,
})

api.interceptors.request.use(
  (config) => {
    const authStore = useAuthStore()
    const token = authStore.token
    // 토큰·사용자 정의 헤더는 우리 API 출처·경로로 가는 요청에만 붙인다 (다른 출처로 토큰이 새지 않게)
    const toOurApi = isApiRequest(config)

    if (token && toOurApi) {
      config.headers['Authorization'] = `Bearer ${token}`
    }
    // 이 요청을 보낸 계정 (재발급 뒤 다시 보낼 때 같은 계정인지 확인)
    config._authUserIdx = token ? authStore.user?.idx ?? null : null

    // 이 요청을 몇 ms까지 기다리는지 서버에 알린다. 서버는 이 시간이 지난 요청을 처리하지 않는다(503).
    const timeoutHeader = requestTimeoutHeaderValue(config)
    if (timeoutHeader && toOurApi) {
      config.headers[REQUEST_TIMEOUT_HEADER] = timeoutHeader
    }

    const isFormDataRequest =
      typeof FormData !== 'undefined' &&
      config.data instanceof FormData

    if (isFormDataRequest) {
      delete config.headers['Content-Type']
      delete config.headers['content-type']
      return config
    }

    if (config.method === 'post' && !config.headers['Content-Type'] && !config.headers['content-type']) {
      config.headers['Content-Type'] = 'application/json'
    }

    return config
  },
  (error) => Promise.reject(error)
)

// 동시에 401을 받은 요청들은 재발급 한 번을 함께 기다린다 (회전하는 refresh token을 병렬 호출로 두 번 쓰지 않게)
const reissueAccessToken = createSingleFlight(async () => {
  const res = await axios.post('/auth/reissue', {}, {
    baseURL: API_BASE_URL,
    withCredentials: true,
    timeout: REFRESH_TIMEOUT_MS,
  })
  const newAccessToken = res.headers['authorization']?.replace('Bearer ', '')
  if (newAccessToken) {
    useAuthStore().setToken(newAccessToken)
  }
  return newAccessToken
})

api.interceptors.response.use(
  (response) => response,
  async (error) => {
    const originalRequest = error.config
    const authStore = useAuthStore()

    if (error.response?.status === 401 && originalRequest && !originalRequest._retry && isApiRequest(originalRequest)) {
      originalRequest._retry = true

      let newAccessToken
      try {
        newAccessToken = await reissueAccessToken()
      } catch (refreshError) {
        // 재발급 거절(401·403)일 때만 로그아웃. 네트워크·시간 초과·5xx(예: DB 전환 중 503)는 일시 장애라 로그인 상태를 지킨다.
        // 원래 요청은 결과를 모르는 실패로 돌려준다 (쓰기라면 같은 Idempotency-Key로 다시 확인).
        if (isRefreshRejected(refreshError)) {
          authStore.logout()
          window.location.href = '/login'
        }
        return Promise.reject(refreshError)
      }

      // 그 사이 로그아웃했거나 다른 계정으로 바뀌었으면 원래 요청을 다른 계정으로 보내지 않는다
      if (newAccessToken && mayReplayAs(originalRequest._authUserIdx, authStore.user?.idx ?? null)) {
        originalRequest.headers['Authorization'] = `Bearer ${newAccessToken}`
        return api(originalRequest)
      }
    }

    return Promise.reject(error)
  }
)

export default api
