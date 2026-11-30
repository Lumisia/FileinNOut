// 드라이브 업로드 조각 처리 도우미 (FilesUploadWidget, ChatRoom 공용)
// 서버(UploadService)가 조각 계획(partOffset/partSize)과 조각별 presigned URL을 내려주면,
// 화면은 그대로 잘라 올리고 응답의 ETag를 모아 완료 요청에 담는다.

const OLD_CHUNK_BYTES = 80 * 1024 * 1024
const REFRESH_MARGIN_SECONDS = 5 * 60

// 저장소 응답의 ETag. 저장소 CORS가 ETag를 노출하지 않으면 null (서버가 조각 목록 값으로 채운다)
export function extractETag(headers) {
  if (!headers) return null
  if (typeof headers.get === 'function') {
    return headers.get('ETag') ?? headers.get('etag') ?? null
  }
  return headers.etag ?? headers.ETag ?? null
}

// presigned URL이 만료 5분 전이면 새로 받는다
export function needsFreshUrl(issuedAtMs, expiresInSec, nowMs = Date.now()) {
  if (issuedAtMs == null || !expiresInSec) return false
  return nowMs >= issuedAtMs + (Number(expiresInSec) - REFRESH_MARGIN_SECONDS) * 1000
}

function isExpired(meta, nowMs) {
  if (meta?.issuedAtMs == null || !meta?.presignedUrlExpiresIn) return false
  return nowMs >= meta.issuedAtMs + Number(meta.presignedUrlExpiresIn) * 1000
}

// URL 다시 받기는 새 서버(조각 위치 정보를 주는 서버)만 지원한다. 옛 서버가 준 URL은 만료까지 그대로 쓴다
export function canRefreshUrl(meta) {
  return meta?.partOffset != null && meta?.partSize != null && Boolean(meta?.finalObjectKey)
}

// 조각을 올리기 직전에 부른다. 곧 만료되면 refresh(meta)로 새 URL을 받아 meta를 바꾼다.
// 새로 받기가 실패해도 아직 만료 전이면 지금 URL로 계속한다
export async function ensureFreshUrl(meta, refresh, nowMs = Date.now()) {
  if (!canRefreshUrl(meta) || !needsFreshUrl(meta?.issuedAtMs, meta?.presignedUrlExpiresIn, nowMs)) {
    return meta
  }
  try {
    const fresh = await refresh(meta)
    if (fresh?.presignedUploadUrl) {
      Object.assign(meta, {
        presignedUploadUrl: fresh.presignedUploadUrl,
        presignedUrlExpiresIn: fresh.presignedUrlExpiresIn,
        issuedAtMs: nowMs,
      })
    }
  } catch (error) {
    if (isExpired(meta, nowMs)) throw error
  }
  return meta
}

// 서버 오류 코드: 3511 저장소 일시 실패, 3515 다른 완료 요청이 처리 중
const RETRYABLE_COMPLETE_CODES = new Set([3511, 3515])

// 완료 요청을 다시 보내 볼 만한 오류인지 (응답 유실·서버 오류·일시 실패). 서버는 실패하면 세션을 되돌려 두고,
// 이미 완료됐으면 같은 파일 번호를 돌려준다
export function isRetryableCompleteError(error) {
  if (!error || error.name === 'AbortError' || error.code === 'ERR_CANCELED') return false
  const response = error.response
  if (!response) return Boolean(error.request) || error.code === 'ERR_NETWORK' || error.code === 'ECONNABORTED'
  if (Number(response.status) >= 500) return true
  return RETRYABLE_COMPLETE_CODES.has(Number(response.data?.code))
}

const sleepMs = (ms) => new Promise((resolve) => setTimeout(resolve, ms))

export async function withRetry(fn, { attempts = 3, delaysMs = [1000, 3000], isRetryable = () => false, sleep = sleepMs } = {}) {
  for (let attempt = 1; ; attempt += 1) {
    try {
      return await fn(attempt)
    } catch (error) {
      if (attempt >= attempts || !isRetryable(error)) throw error
      await sleep(delaysMs[Math.min(attempt - 1, delaysMs.length - 1)])
    }
  }
}

// 완료 단계에서 난 오류라고 표시한다 (취소 여부 판단용)
export function markCompletePhase(error) {
  if (error && typeof error === 'object') error.uploadPhase = 'complete'
  return error
}

// 실패한 업로드를 바로 취소할지. 완료 단계의 일시 오류는 취소하지 않는다: 서버에서는 완료됐을 수 있고,
// 아니면 세션 기한이 지나 서버가 정리한다. 조각 업로드 실패·사용자 취소·복구 불가 오류는 바로 취소
export function shouldAbortAfterFailure(error) {
  return !(error?.uploadPhase === 'complete' && isRetryableCompleteError(error))
}

// 이 조각이 파일의 어디부터 어디까지인지. 옛 서버 응답(위치 정보 없음)은 예전 80MiB 규칙으로 계산
export function partRange(meta, fileSize) {
  const size = Number(fileSize || 0)
  if (meta?.partOffset != null && meta?.partSize != null) {
    const start = Number(meta.partOffset)
    return { start, end: start + Number(meta.partSize) }
  }
  const index = Number(meta?.partitionIndex || 1)
  const count = Number(meta?.partitionCount || 1)
  const start = (index - 1) * OLD_CHUNK_BYTES
  const end = index === count ? size : Math.min(start + OLD_CHUNK_BYTES, size)
  return { start, end }
}

function finalKeyOf(metas) {
  const first = Array.isArray(metas) ? metas[0] : null
  return first?.finalObjectKey || first?.objectKey || null
}

// 옛 서버가 시작한 업로드는 임시 조각 키(objectKey ≠ finalObjectKey)를 서버에 알려 줘야 한다
function legacyChunkKeys(metas, finalObjectKey) {
  return (Array.isArray(metas) ? metas : [])
    .map((meta) => meta?.objectKey)
    .filter((key) => key && key !== finalObjectKey)
}

export function buildCompletePayload({ fileOriginName, fileFormat, fileSize, metas, etags, parentId, relativePath, lastModified }) {
  const finalObjectKey = finalKeyOf(metas)
  const chunkObjectKeys = legacyChunkKeys(metas, finalObjectKey)
  const nativeMultipart = Array.isArray(metas) && metas[0]?.partitioned === true && chunkObjectKeys.length === 0
  const parts = nativeMultipart
    ? metas.map((meta, index) => ({
      partNumber: Number(meta?.partitionIndex || index + 1),
      etag: etags?.[index] ?? null,
    }))
    : []

  return {
    fileOriginName,
    fileFormat,
    fileSize: Number(fileSize || 0),
    finalObjectKey,
    chunkObjectKeys,
    parts,
    parentId,
    relativePath,
    lastModified: Number(lastModified || 0) || 0,
  }
}

export function buildAbortPayload(metas) {
  const finalObjectKey = finalKeyOf(metas)
  return {
    finalObjectKey,
    chunkObjectKeys: legacyChunkKeys(metas, finalObjectKey),
  }
}
