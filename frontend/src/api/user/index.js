import axios from 'axios'
import { api } from '@/plugins/axiosinterceptor'
import { apiPath } from '@/utils/backendUrl'

// Use only the HttpOnly cookie, without a previous account's header or the 401 retry.
export async function completeOAuthLogin() {
  const response = await axios.post(
    apiPath('/auth/reissue'),
    {},
    { withCredentials: true, timeout: 10000 },
  )
  const token = /^Bearer\s+(\S+)$/i.exec(response.headers.authorization || '')?.[1]
  if (!token) throw new Error('소셜 로그인 인증을 완료하지 못했습니다.')
  return token
}

const signup = async (req) => {
  const res = await api.post('/user/signup', req)

  return res
}

const login = async (req) => {
  const res = await api.post('/login', req)

  return res
}

const logout = async () => {
  const res = await api.post('/auth/logout')
  return res
}

export default { signup, login, logout }
