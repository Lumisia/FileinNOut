// 쓰기 요청을 "같은 의도 = 같은 키"로 보내서, 응답을 못 받고 다시 눌러도 서버가 한 번만 처리하게 한다.
// 서버 쪽 규칙: 같은 키 + 같은 내용 → 저장된 응답 재전송, 처리 중 → 409, 다른 내용 → 422 (IETF Idempotency-Key 초안).

export const IDEMPOTENCY_HEADER = 'Idempotency-Key'
export const REQUEST_TIMEOUT_HEADER = 'X-Request-Timeout-Ms'

function uuidFromRandomBytes(getRandomValues) {
  const bytes = new Uint8Array(16)
  getRandomValues(bytes)
  bytes[6] = (bytes[6] & 0x0f) | 0x40 // version 4
  bytes[8] = (bytes[8] & 0x3f) | 0x80 // RFC 4122 variant
  const hex = Array.from(bytes, (b) => b.toString(16).padStart(2, '0')).join('')
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`
}

/** UUID v4. crypto.randomUUID는 보안 컨텍스트(HTTPS·localhost)에서만 있어서 getRandomValues로 대신 만든다. */
export function createIdempotencyKey(cryptoImpl = globalThis.crypto) {
  if (typeof cryptoImpl?.randomUUID === 'function') {
    return cryptoImpl.randomUUID()
  }
  if (typeof cryptoImpl?.getRandomValues === 'function') {
    return uuidFromRandomBytes((bytes) => cryptoImpl.getRandomValues(bytes))
  }
  throw new Error('No secure random source for an idempotency key')
}

/**
 * 실패한 쓰기 요청이 서버에서 어떻게 됐는지 분류한다.
 * - unknown: 응답이 없거나(시간 초과·네트워크) 5xx. 서버가 처리했을 수도 있다 → 같은 키로 다시 보내야 안전하다.
 * - in-progress: 409 + 업무 코드 4090(IDEMPOTENCY_REQUEST_IN_PROGRESS). 같은 키 요청을 서버가 아직 처리 중이다.
 *   본문에 다른 코드가 있는 409는 다른 충돌이라 'rejected'로 본다 (다시 물어도 같은 답).
 * - payload-mismatch: 422. 같은 키로 다른 내용을 보냈다.
 * - auth: 401·403. 인증 단계에서 막혀 처리되지 않았다.
 * - rejected: 그 밖의 4xx. 서버가 거절했고 쓰지 않았다.
 */
const IN_PROGRESS_CODE = 4090

export function classifyWriteError(error) {
  const status = error?.response?.status
  if (!status) return 'unknown'
  if (status === 409) {
    const code = error?.response?.data?.code
    return code == null || code === IN_PROGRESS_CODE ? 'in-progress' : 'rejected'
  }
  if (status === 422) return 'payload-mismatch'
  if (status === 401 || status === 403) return 'auth'
  if (status >= 500) return 'unknown'
  return 'rejected'
}

/** 결과를 모르는 동안 같은 의도(예: 같은 폴더 안 같은 이름)에 같은 키를 다시 쓴다. */
export function createIntentKeyStore({ ttlMs = 10 * 60 * 1000, now = () => Date.now(), newKey = createIdempotencyKey } = {}) {
  const entries = new Map()

  const prune = () => {
    const current = now()
    for (const [intent, entry] of entries) {
      if (entry.expiresAt <= current) entries.delete(intent)
    }
  }

  return {
    keyFor(intent) {
      prune()
      const existing = entries.get(intent)
      if (existing) return existing.key
      const key = newKey()
      entries.set(intent, { key, expiresAt: now() + ttlMs })
      return key
    },
    forget(intent) {
      entries.delete(intent)
    },
    size() {
      prune()
      return entries.size
    },
  }
}

const defaultSleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms))

/**
 * 같은 키로 보낸 요청이 409(처리 중)이면 잠깐 기다렸다가 같은 키로 다시 물어본다.
 * 서버는 끝난 요청이면 저장된 응답을 다시 주므로, 두 번 처리되지 않는다.
 * 대기는 delayMs의 0.5~1.5배(지터, AWS Builders' Library): 여러 탭·사용자가 같은 순간에 다시 묻지 않게.
 * 횟수(4번)·간격(1초)은 앱 정책이다(표준 수치 아님). 서버 리스 60초보다 짧아 오래 걸리는 처리는 결국 409로 끝난다.
 */
export async function sendIdempotent(send, { attempts = 4, delayMs = 1000, sleep = defaultSleep, random = Math.random } = {}) {
  let lastError
  for (let attempt = 1; attempt <= attempts; attempt += 1) {
    try {
      return await send()
    } catch (error) {
      lastError = error
      if (classifyWriteError(error) !== 'in-progress' || attempt === attempts) {
        throw error
      }
      await sleep(Math.round(delayMs * (0.5 + random())))
    }
  }
  throw lastError
}

/** 클라이언트 시간 제한을 서버에 알려 준다(서버는 이 시간이 지난 요청을 처리하지 않는다). 상대 시간이라 시계 차이가 없다. */
export function requestTimeoutHeaderValue(config) {
  const timeout = Number(config?.timeout)
  if (!Number.isFinite(timeout) || timeout <= 0) return null
  return String(Math.floor(timeout))
}

// axios isAbsoluteURL과 같은 규칙: 'scheme://' 또는 '//'(프로토콜 상대)로 시작하면 baseURL을 붙이지 않는다
const ABSOLUTE_URL = /^([a-z][a-z\d+\-.]*:)?\/\//i

function resolveUrl(value, origin) {
  try {
    return origin ? new URL(value, origin) : new URL(value)
  } catch {
    return null
  }
}

/**
 * 우리 API로 가는 요청인지 (외부 저장소 presigned URL 같은 다른 출처에는 인증·사용자 정의 헤더를 붙이지 않는다).
 * axios가 실제로 보낼 주소를 만든 뒤(상대 주소 = baseURL + url) 출처(scheme·host·port)와 API 경로 경계를 비교한다.
 * 문자열 접두사 비교는 '//다른호스트', 'example.test.evil', '/api2'를 통과시킨다.
 * origin: 상대 baseURL('/api')을 풀 페이지 출처. 브라우저에서는 location.origin.
 */
export function isApiRequest(config, origin = globalThis.location?.origin) {
  const base = resolveUrl(String(config?.baseURL ?? ''), origin)
  if (!base) return false
  const url = String(config?.url ?? '')
  const target = ABSOLUTE_URL.test(url)
    ? resolveUrl(url, origin)
    : resolveUrl(`${base.href.replace(/\/+$/, '')}/${url.replace(/^\/+/, '')}`, origin)
  if (!target || target.origin !== base.origin) return false
  const basePath = base.pathname.replace(/\/+$/, '')
  return basePath === '' || target.pathname === basePath || target.pathname.startsWith(`${basePath}/`)
}
