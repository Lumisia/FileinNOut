import { createPinia, setActivePinia } from 'pinia'
import { expect, it, vi } from 'vitest'
import { useFileStore } from './useFileStore'
import { createFolder, fetchFileList } from '@/api/filesApi.js'

vi.mock('@/stores/useAuthStore', () => ({ useAuthStore: () => ({}) }))
vi.mock('@/api/filesApi.js', () => ({
  createFolder: vi.fn(),
  fetchFileList: vi.fn(),
  fetchSharedFileList: vi.fn(async () => []),
  fetchSentSharedFileList: vi.fn(async () => []),
  fetchStorageSummary: vi.fn(async () => ({})),
}))

it('reports an inconclusive folder creation and failed refresh, retaining the key for retry', async () => {
  setActivePinia(createPinia())
  const store = useFileStore()
  const createError = new Error('timeout')
  const refreshError = new Error('offline')
  createFolder.mockRejectedValueOnce(createError).mockResolvedValueOnce({})
  fetchFileList.mockRejectedValueOnce(refreshError).mockResolvedValueOnce([])

  await expect(store.createFolder('회의록')).rejects.toMatchObject({
    message: expect.stringContaining('목록도 불러오지 못했습니다'),
    cause: { errors: [createError, refreshError] },
  })
  await expect(store.createFolder('회의록')).resolves.toBe(true)
  const key = createFolder.mock.calls[0][2]
  expect(key).toBeTruthy()
  expect(createFolder.mock.calls[1][2]).toBe(key)
})
