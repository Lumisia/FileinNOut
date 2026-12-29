// Settle palette changes in the same paint. Keep geometry, focus and panel motion running.
export function applyWorkspaceTheme(dark) {
  const root = document.documentElement
  if (root.classList.contains('dark') === dark) return
  root.classList.toggle('dark', dark)
  for (const animation of document.getAnimations?.() ?? []) {
    if (animation.transitionProperty?.match(/(?:color|shadow)$|^(?:fill|stroke)$/)) {
      animation.finish()
    }
  }
}
