import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import Chat from './Chat.vue'

const api = vi.hoisted(() => ({ get: vi.fn(), post: vi.fn() }))
vi.mock('@/plugins/axiosinterceptor.js', () => ({ default: api }))
vi.mock('@/api/filesApi', () => ({}))
vi.mock('@/stores/useAuthStore', () => ({ useAuthStore: () => ({ user: { idx: 1 } }) }))
vi.mock('@/stores/useToastStore', () => ({ useToastStore: () => ({}) }))
vi.mock('@/composables/useDialog', () => ({ useDialog: () => ({}) }))
vi.mock('@/components/group/GroupChatInviteModal.vue', () => ({ default: { template: '<div />' } }))
vi.mock('sockjs-client', () => ({ default: class {} }))
vi.mock('stompjs', () => ({ default: { over: () => ({ connect() {}, disconnect() {} }) } }))

function deferred() {
  let resolve, reject
  const promise = new Promise((done, fail) => { resolve = done; reject = fail })
  return { promise, resolve, reject }
}

let wrapper
beforeEach(() => {
  vi.stubGlobal('IntersectionObserver', class { observe() {} disconnect() {} })
  vi.stubGlobal('navigator', { serviceWorker: { addEventListener() {}, removeEventListener() {} } })
  api.get.mockImplementation(async path => path === '/chatRoom/list'
    ? { data: { result: { boardList: [{ idx: 7, title: '회의' }] } } }
    : { data: { success: true, result: { messageList: [] } } })
  api.post.mockResolvedValue({})
})
afterEach(() => {
  wrapper.unmount()
  vi.unstubAllGlobals()
  vi.resetAllMocks()
})

async function openRoom() {
  wrapper = mount(Chat, { props: { isOpen: true, onClose: () => wrapper.setProps({ isOpen: false }) } })
  await flushPromises()
  await wrapper.get('.chat-row').trigger('click')
  await flushPromises()
  expect(wrapper.find('.chat-conversation').exists()).toBe(true)
}

it('closes immediately, keeps the conversation visible during the slide and leaves once', async () => {
  await openRoom()
  const slide = deferred()
  wrapper.get('#team-chat').element.getAnimations = () => [{ finished: slide.promise }]
  await wrapper.get('.close-button').trigger('click')
  expect(wrapper.emitted('close')).toHaveLength(1)
  expect(wrapper.get('#team-chat').classes()).toContain('chat-panel-closed')
  expect(wrapper.find('.chat-conversation').exists()).toBe(true)
  slide.resolve()
  await flushPromises()
  expect(wrapper.find('.chat-row').exists()).toBe(true)
  expect(api.post.mock.calls.filter(([url]) => url.endsWith('/leave'))).toEqual([['/chatRoom/7/leave']])
})

it('keeps the room open when the user reverses a closing transition', async () => {
  await openRoom()
  const slide = deferred()
  wrapper.get('#team-chat').element.getAnimations = () => [{ finished: slide.promise }]
  await wrapper.get('.close-button').trigger('click')
  await wrapper.setProps({ isOpen: true })
  slide.reject(new Error('interrupted'))
  await flushPromises()
  expect(wrapper.find('.chat-conversation').exists()).toBe(true)
  expect(api.post).not.toHaveBeenCalledWith('/chatRoom/7/leave')
})

it('handles no motion and a late room entry without starting a background session', async () => {
  const enter = deferred()
  api.post.mockReturnValueOnce(enter.promise)
  await openRoom()
  await wrapper.get('.close-button').trigger('click')
  await flushPromises()
  expect(wrapper.find('.chat-row').exists()).toBe(true)
  enter.resolve()
  await flushPromises()
  expect(api.post).toHaveBeenCalledWith('/chatRoom/7/leave')
  expect(api.get).not.toHaveBeenCalledWith('/chat/7/history', expect.anything())
})
