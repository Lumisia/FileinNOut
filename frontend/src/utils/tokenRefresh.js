// Access token reissue rules for the axios interceptor (kept free of axios/pinia so they can be unit-tested).
// Microsoft transient-fault guidance: treat only definite failures as final; an outage is not a logout.

/** Upper bound for the reissue call itself (the default axios timeout is 0 = wait forever). */
export const REFRESH_TIMEOUT_MS = 5000

/** The server refused the refresh token (401/403): the session is over. Anything else (network, timeout, 5xx) is not. */
export function isRefreshRejected(error) {
  const status = error?.response?.status
  return status === 401 || status === 403
}

/**
 * Runs `run` once for all callers that arrive while it is pending, and again for the next caller after it settles.
 * Several requests that get 401 at the same time then share one reissue, so a rotating refresh token is not spent
 * twice by parallel reissue calls.
 */
export function createSingleFlight(run) {
  let pending = null
  return () => {
    if (!pending) {
      // starts now (the executor runs synchronously; a synchronous throw becomes a rejection)
      pending = new Promise((resolve) => resolve(run()))
        .finally(() => {
          pending = null
        })
    }
    return pending
  }
}

/**
 * Replay a request after reissue only as the account that sent it. A request sent without a token (page reload,
 * token not restored yet) may be replayed with the new one. If the user logged out or switched accounts meanwhile,
 * the queued write must not run under another identity.
 */
export function mayReplayAs(sentUserIdx, currentUserIdx) {
  if (sentUserIdx == null) return true
  return currentUserIdx != null && sentUserIdx === currentUserIdx
}
