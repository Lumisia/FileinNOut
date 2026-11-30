import { describe, expect, it } from 'vitest'
import {
  buildAbortPayload,
  buildCompletePayload,
  extractETag,
  needsFreshUrl,
  partRange,
} from './uploadParts.js'

const MIB = 1024 * 1024

const multipartMetas = [
  { finalObjectKey: '10/f.bin', objectKey: '10/f.bin', partitioned: true, partitionIndex: 1, partitionCount: 3, partOffset: 0, partSize: 80 * MIB },
  { finalObjectKey: '10/f.bin', objectKey: '10/f.bin', partitioned: true, partitionIndex: 2, partitionCount: 3, partOffset: 80 * MIB, partSize: 80 * MIB },
  { finalObjectKey: '10/f.bin', objectKey: '10/f.bin', partitioned: true, partitionIndex: 3, partitionCount: 3, partOffset: 160 * MIB, partSize: 11 * MIB },
]

describe('extractETag', () => {
  it('reads axios-style header objects', () => {
    expect(extractETag({ etag: '"a"' })).toBe('"a"')
    expect(extractETag({ ETag: '"b"' })).toBe('"b"')
  })

  it('reads fetch Headers', () => {
    expect(extractETag(new Headers({ ETag: '"c"' }))).toBe('"c"')
  })

  it('returns null instead of failing when the header is not exposed', () => {
    expect(extractETag({})).toBeNull()
    expect(extractETag(new Headers())).toBeNull()
    expect(extractETag(undefined)).toBeNull()
  })
})

describe('needsFreshUrl', () => {
  it('asks for a new URL within 5 minutes of expiry', () => {
    expect(needsFreshUrl(0, 1800, 1500 * 1000)).toBe(true)
    expect(needsFreshUrl(0, 1800, 1000 * 1000)).toBe(false)
  })

  it('never refreshes when issue time or lifetime is unknown', () => {
    expect(needsFreshUrl(undefined, 1800, 10_000_000)).toBe(false)
    expect(needsFreshUrl(0, undefined, 10_000_000)).toBe(false)
  })
})

describe('partRange', () => {
  it('uses the server plan when present', () => {
    expect(partRange(multipartMetas[2], 171 * MIB)).toEqual({ start: 160 * MIB, end: 171 * MIB })
  })

  it('falls back to the old 80MiB rule for responses without offsets', () => {
    const legacy = { partitionIndex: 2, partitionCount: 2 }
    expect(partRange(legacy, 160 * MIB + 1)).toEqual({ start: 80 * MIB, end: 160 * MIB + 1 })
  })
})

describe('buildCompletePayload', () => {
  const base = { fileOriginName: 'f.bin', fileFormat: 'bin', fileSize: 171 * MIB, parentId: null, relativePath: 'f.bin', lastModified: 1 }

  it('sends every part number with the ETag the browser saw (null when unreadable)', () => {
    const payload = buildCompletePayload({ ...base, metas: multipartMetas, etags: ['"e1"', null, '"e3"'] })

    expect(payload.finalObjectKey).toBe('10/f.bin')
    expect(payload.parts).toEqual([
      { partNumber: 1, etag: '"e1"' },
      { partNumber: 2, etag: null },
      { partNumber: 3, etag: '"e3"' },
    ])
    expect(payload.chunkObjectKeys).toEqual([])
  })

  it('sends no parts for a single upload', () => {
    const payload = buildCompletePayload({
      ...base, fileSize: MIB,
      metas: [{ finalObjectKey: '10/s.txt', objectKey: '10/s.txt', partitioned: false, partitionIndex: 1, partitionCount: 1 }],
      etags: ['"x"'],
    })

    expect(payload.parts).toEqual([])
    expect(payload.chunkObjectKeys).toEqual([])
  })

  it('keeps temporary chunk keys for uploads started by the old server', () => {
    const legacy = [
      { finalObjectKey: '10/f.bin', objectKey: '10/tmp/x.part00001of00002.bin', partitioned: true, partitionIndex: 1, partitionCount: 2 },
      { finalObjectKey: '10/f.bin', objectKey: '10/tmp/x.part00002of00002.bin', partitioned: true, partitionIndex: 2, partitionCount: 2 },
    ]
    const payload = buildCompletePayload({ ...base, metas: legacy, etags: [] })

    expect(payload.chunkObjectKeys).toEqual(['10/tmp/x.part00001of00002.bin', '10/tmp/x.part00002of00002.bin'])
    expect(payload.parts).toEqual([])
  })
})

describe('buildAbortPayload', () => {
  it('sends only the final key for new uploads', () => {
    expect(buildAbortPayload(multipartMetas)).toEqual({ finalObjectKey: '10/f.bin', chunkObjectKeys: [] })
  })

  it('returns null final key when there is nothing to abort', () => {
    expect(buildAbortPayload([]).finalObjectKey).toBeNull()
  })
})
