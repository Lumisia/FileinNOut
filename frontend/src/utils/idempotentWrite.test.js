import { test } from 'node:test'
import assert from 'node:assert/strict'
import {
  classifyWriteError,
  createIdempotencyKey,
  createIntentKeyStore,
  isApiRequest,
  requestTimeoutHeaderValue,
  sendIdempotent,
} from './idempotentWrite.js'

const httpError = (status) => Object.assign(new Error(`HTTP ${status}`), { response: { status } })
const UUID_V4 = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/

test('createIdempotencyKey uses randomUUID or falls back to getRandomValues', () => {
  assert.match(createIdempotencyKey(), UUID_V4)
  const fallback = createIdempotencyKey({ getRandomValues: (bytes) => bytes.fill(0xab) })
  assert.match(fallback, UUID_V4)
  assert.throws(() => createIdempotencyKey({}))
})

test('classifyWriteError separates unknown outcomes from definite rejections', () => {
  assert.equal(classifyWriteError(Object.assign(new Error('timeout of 5000ms exceeded'), { code: 'ECONNABORTED' })), 'unknown')
  assert.equal(classifyWriteError(new Error('Network Error')), 'unknown')
  assert.equal(classifyWriteError(httpError(500)), 'unknown')
  assert.equal(classifyWriteError(httpError(502)), 'unknown')
  assert.equal(classifyWriteError(httpError(503)), 'unknown')
  assert.equal(classifyWriteError(httpError(409)), 'in-progress')
  // Only the idempotency "still running" conflict (code 4090) means "ask again"
  const conflict = (code) => Object.assign(httpError(409), { response: { status: 409, data: { success: false, code } } })
  assert.equal(classifyWriteError(conflict(4090)), 'in-progress')
  assert.equal(classifyWriteError(conflict(4091)), 'rejected')
  assert.equal(classifyWriteError(httpError(422)), 'payload-mismatch')
  assert.equal(classifyWriteError(httpError(401)), 'auth')
  assert.equal(classifyWriteError(httpError(403)), 'auth')
  assert.equal(classifyWriteError(httpError(400)), 'rejected')
  assert.equal(classifyWriteError(httpError(404)), 'rejected')
})

test('intent key store reuses a key for the same intent until forgotten or expired', () => {
  let clock = 0
  let counter = 0
  const store = createIntentKeyStore({ ttlMs: 1000, now: () => clock, newKey: () => `k${++counter}` })

  assert.equal(store.keyFor('root/reports'), 'k1')
  assert.equal(store.keyFor('root/reports'), 'k1')
  assert.equal(store.keyFor('root/photos'), 'k2')

  store.forget('root/reports')
  assert.equal(store.keyFor('root/reports'), 'k3')

  clock = 1000
  assert.equal(store.keyFor('root/reports'), 'k4')
  assert.equal(store.size(), 1)
})

test('sendIdempotent waits and asks again while the server says 409', async () => {
  const sleeps = []
  let calls = 0
  const result = await sendIdempotent(async () => {
    calls += 1
    if (calls < 3) throw httpError(409)
    return 'created'
  }, { attempts: 4, delayMs: 1000, sleep: async (ms) => sleeps.push(ms), random: () => 0.5 })

  assert.equal(result, 'created')
  assert.equal(calls, 3)
  assert.deepEqual(sleeps, [1000, 1000])
})

test('sendIdempotent spreads its waits with jitter (0.5x to 1.5x of delayMs)', async () => {
  const sleeps = []
  let calls = 0
  const values = [0, 0.999]
  await sendIdempotent(async () => {
    calls += 1
    if (calls < 3) throw httpError(409)
    return 'created'
  }, { delayMs: 1000, sleep: async (ms) => sleeps.push(ms), random: () => values.shift() })
  assert.deepEqual(sleeps, [500, 1499])
})

test('sendIdempotent gives up after the last attempt and never repeats other errors', async () => {
  let calls = 0
  await assert.rejects(sendIdempotent(async () => { calls += 1; throw httpError(409) },
    { attempts: 3, sleep: async () => {} }), /HTTP 409/)
  assert.equal(calls, 3)

  calls = 0
  await assert.rejects(sendIdempotent(async () => { calls += 1; throw httpError(500) },
    { attempts: 3, sleep: async () => {} }), /HTTP 500/)
  assert.equal(calls, 1)
})

test('request timeout header mirrors a positive axios timeout only', () => {
  assert.equal(requestTimeoutHeaderValue({ timeout: 5000 }), '5000')
  assert.equal(requestTimeoutHeaderValue({ timeout: 600000 }), '600000')
  assert.equal(requestTimeoutHeaderValue({ timeout: 0 }), null)
  assert.equal(requestTimeoutHeaderValue({}), null)
})

test('custom headers go only to our API, not to other origins', () => {
  assert.equal(isApiRequest({ url: '/file/folder', baseURL: 'https://example.test/api' }), true)
  assert.equal(isApiRequest({ url: 'https://example.test/api/file/list', baseURL: 'https://example.test/api' }), true)
  assert.equal(isApiRequest({ url: 'https://bucket.storage.example/obj?X-Amz-Signature=x', baseURL: 'https://example.test/api' }), false)
})

// axios treats '//host' as absolute, and a string prefix check lets look-alike hosts and paths through
test('API check compares origin and the path boundary, like axios resolves the URL', () => {
  const base = 'https://example.test/api'
  assert.equal(isApiRequest({ url: '//evil.test/api/x', baseURL: base }), false)
  assert.equal(isApiRequest({ url: 'https://example.test.evil/api/x', baseURL: base }), false)
  assert.equal(isApiRequest({ url: 'https://example.test/api2/x', baseURL: base }), false)
  assert.equal(isApiRequest({ url: 'https://example.test/api', baseURL: base }), true)
  assert.equal(isApiRequest({ url: 'file/list', baseURL: base + '/' }), true)

  // relative base ('/api', the default VITE_API_BASE_URL) resolves against the page origin
  const origin = 'https://app.test'
  assert.equal(isApiRequest({ url: '/file/folder', baseURL: '/api' }, origin), true)
  assert.equal(isApiRequest({ url: 'https://app.test/api/file', baseURL: '/api' }, origin), true)
  assert.equal(isApiRequest({ url: '//evil.test/api/file', baseURL: '/api' }, origin), false)
  assert.equal(isApiRequest({ url: 'https://app.test/apix', baseURL: '/api' }, origin), false)
  // without a page origin a relative base cannot be resolved: send nothing extra
  assert.equal(isApiRequest({ url: '/file/folder', baseURL: '/api' }, undefined), false)
})
