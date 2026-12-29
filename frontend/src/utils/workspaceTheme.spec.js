import { afterEach, expect, it, vi } from 'vitest'
import { applyWorkspaceTheme } from './workspaceTheme'

afterEach(() => {
  document.documentElement.classList.remove('dark')
  delete document.getAnimations
})

it('changes both ways without interrupting sidebar, chat or mascot animation', () => {
  const transitions = [
    'background-color',
    'border-bottom-color',
    'color',
    'box-shadow',
    'width',
    'margin-right',
    'opacity',
    'transform',
    undefined,
  ].map((transitionProperty) => ({ transitionProperty, finish: vi.fn() }))
  document.getAnimations = vi.fn(() => transitions)
  for (const dark of [true, false]) {
    applyWorkspaceTheme(dark)
    expect(document.documentElement.classList.contains('dark')).toBe(dark)
  }
  transitions.slice(0, 4).forEach((animation) => expect(animation.finish).toHaveBeenCalledTimes(2))
  transitions.slice(4).forEach((animation) => expect(animation.finish).not.toHaveBeenCalled())
})

it('also changes the theme without Web Animations support', () => {
  applyWorkspaceTheme(true)
  expect(document.documentElement.classList.contains('dark')).toBe(true)
})
