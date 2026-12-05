import assert from 'node:assert/strict'
import { test } from 'node:test'
import { REFRESH_TIMEOUT_MS, createSingleFlight, isRefreshRejected, mayReplayAs } from './tokenRefresh.js'

test('only a refused reissue (401/403) means the session is over; outages do not log the user out', () => {
  assert.equal(isRefreshRejected({ response: { status: 401 } }), true)
  assert.equal(isRefreshRejected({ response: { status: 403 } }), true)
  assert.equal(isRefreshRejected({ response: { status: 503 } }), false)
  assert.equal(isRefreshRejected({ response: { status: 500 } }), false)
  assert.equal(isRefreshRejected({ code: 'ECONNABORTED' }), false) // timeout
  assert.equal(isRefreshRejected({ code: 'ERR_NETWORK' }), false)
  assert.ok(REFRESH_TIMEOUT_MS > 0 && REFRESH_TIMEOUT_MS <= 10000)
})

test('concurrent 401s share one reissue; the next 401 after it settles starts a new one', async () => {
  let runs = 0
  let release
  const refresh = createSingleFlight(() => {
    runs += 1
    return new Promise((resolve) => { release = resolve })
  })
  const a = refresh()
  const b = refresh()
  assert.equal(a, b)
  release('token-1')
  assert.deepEqual(await Promise.all([a, b]), ['token-1', 'token-1'])
  assert.equal(runs, 1)

  const c = refresh()
  release('token-2')
  assert.equal(await c, 'token-2')
  assert.equal(runs, 2)
})

test('a failed reissue is shared too, and does not block the next attempt', async () => {
  let runs = 0
  const refresh = createSingleFlight(async () => {
    runs += 1
    if (runs === 1) throw Object.assign(new Error('down'), { response: { status: 503 } })
    return 'token'
  })
  await assert.rejects(Promise.all([refresh(), refresh()]))
  assert.equal(runs, 1)
  assert.equal(await refresh(), 'token')
})

test('a request is replayed only for the account that sent it', () => {
  assert.equal(mayReplayAs(7, 7), true)
  assert.equal(mayReplayAs(7, 8), false) // logged in as someone else meanwhile
  assert.equal(mayReplayAs(7, null), false) // logged out meanwhile
  assert.equal(mayReplayAs(null, 7), true) // sent before the token was restored (page reload): replay with it
})
