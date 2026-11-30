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
