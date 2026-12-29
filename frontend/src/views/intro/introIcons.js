// A stable hit area surrounds each animated object. The four interactions
// share the page's motion switch but do not consume clicks or touch scrolling.
export function enableIcons(root, signal, reduced) {
  const icons = [...root.querySelectorAll('.sat')]
  const writing = icons[1].querySelector('.writing')
  const pen = writing.querySelector('.pen')
  const strokes = [...writing.querySelectorAll('path')].map((path) => {
    const length = path.getTotalLength?.() ?? 0
    path.style.strokeDasharray = length + ' ' + (length + 2)
    return { path, length }
  })
  const clamp = (x) => Math.min(1, Math.max(0, x))
  const ease = (x) => x * x * (3 - 2 * x)
  let frame = 0
  function fileAway(icon) {
    const timing = { duration: 780, easing: 'linear' }
    icon.querySelectorAll('.slip').forEach((slip, i) => {
      const dx = [-107, -12, 88][i],
        dy = [-126, -157, -126][i],
        tilt = [-24, -5, 15][i]
      slip.animate(
        [
          {
            opacity: 0,
            transform:
              'translate(' + dx + '%,' + (dy - 20) + '%) rotate(' + tilt + 'deg) scale(.55)',
            easing: 'ease-out',
          },
          {
            offset: 0.23,
            opacity: 1,
            transform: 'translate(' + dx + '%,' + dy + '%) rotate(' + tilt + 'deg) scale(1)',
            easing: 'ease-in',
          },
          {
            offset: 0.48,
            opacity: 1,
            transform:
              'translate(' + dx * 0.75 + '%,' + (dy + 24) + '%) rotate(' + tilt + 'deg) scale(1)',
            easing: 'cubic-bezier(.52,.04,.68,1)',
          },
          { offset: 0.92, opacity: 1, transform: 'translate(0%,27%) rotate(-14deg) scale(.54)' },
          { opacity: 0, transform: 'translate(0%,27%) rotate(-14deg) scale(.54)' },
        ],
        { ...timing, delay: i * 147 },
      )
    })
    icon
      .querySelector('.flap')
      .animate(
        [
          { transform: 'none' },
          { offset: 0.24, transform: 'translateY(4%) scaleY(.89)' },
          { offset: 0.78, transform: 'translateY(4%) scaleY(.89)' },
          { offset: 0.93, transform: 'translateY(-1%) scaleY(1.02)' },
          { transform: 'none' },
        ],
        { duration: 1170, easing: 'ease-in-out' },
      )
  }
  function sign(icon) {
    cancelAnimationFrame(frame)
    writing.classList.remove('signed')
    const rest = { x: 176, y: 375 }
    let from = rest,
      start = 0
    const moves = []
    for (const { path, length } of strokes) {
      path.style.strokeDashoffset = length + 1
      const to = path.getPointAtLength(0)
      const lift = from === rest ? 195 : 70
      moves.push({ from, to, start, duration: lift })
      start += lift
      const duration = Math.max(55, length * 1.72)
      moves.push({ path, length, start, duration })
      start += duration
      from = path.getPointAtLength(length)
    }
    moves.push({ from, to: { x: 280, y: 366 }, start, duration: 200 })
    writing.classList.add('signing')
    let zero
    function step(now) {
      zero ??= now
      const elapsed = now - zero
      for (const m of moves) {
        const f = clamp((elapsed - m.start) / m.duration)
        if (m.path) m.path.style.strokeDashoffset = (m.length + 1) * (1 - f)
        if (f === 1) continue
        let x, y
        if (m.path) {
          const pt = m.path.getPointAtLength(m.length * f)
          x = pt.x
          y = pt.y
        } else {
          const t = ease(f)
          x = m.from.x + (m.to.x - m.from.x) * t
          y = m.from.y + (m.to.y - m.from.y) * t - Math.sin(Math.PI * t) * 24
        }
        // The graphite tip is at (176,375) in this 440-unit projection.
        pen.setAttribute(
          'transform',
          'translate(' +
            (x - rest.x) +
            ' ' +
            (y - rest.y) +
            ') rotate(' +
            -5 * Math.sin((Math.PI * elapsed) / (start + 200)) +
            ' 176 375)',
        )
        frame = requestAnimationFrame(step)
        return
      }
      pen.setAttribute('transform', 'translate(104 -9)')
      writing.classList.add('signed')
      writing.classList.remove('signing')
      frame = 0
      if (!icon.classList.contains('hot')) putDown()
    }
    frame = requestAnimationFrame(step)
  }
  function putDown() {
    writing.classList.remove('signed')
    pen.removeAttribute('transform')
    if (!reduced())
      pen.animate(
        [
          { transform: 'translate(104px,-9px)' },
          { transform: 'translate(52px,-24px)' },
          { transform: 'translate(0,0)' },
        ],
        { duration: 210, easing: 'ease-in-out' },
      )
  }
  function check(icon) {
    icon.querySelector('.checkmark').animate(
      [
        { opacity: 1, strokeDashoffset: 0 },
        { offset: 0.15, opacity: 0, strokeDashoffset: 0 },
        { offset: 0.16, opacity: 0, strokeDashoffset: 1 },
        { offset: 0.32, opacity: 0, strokeDashoffset: 1 },
        { offset: 0.35, opacity: 1, strokeDashoffset: 0.98, easing: 'cubic-bezier(.4,.1,.22,1)' },
        { offset: 0.94, opacity: 1, strokeDashoffset: 0 },
        { opacity: 1, strokeDashoffset: 0 },
      ],
      { duration: 860 },
    )
  }
  function stop() {
    cancelAnimationFrame(frame)
    frame = 0
    writing.classList.remove('signing', 'signed')
    pen.removeAttribute('transform')
    for (const icon of icons)
      for (const animation of icon.getAnimations?.({ subtree: true }) ?? []) animation.cancel()
  }
  icons.forEach((icon, i) => {
    let over = false,
      focus = false
    function sync() {
      if (icon.classList.contains('hot') === (over || focus)) return
      icon.classList.toggle('hot', over || focus)
      if (!over && !focus) {
        if (i === 1 && writing.classList.contains('signed')) putDown()
        return
      }
      if (reduced() || !icon.animate || !icon.getAnimations || !strokes[0].length) return
      if (i === 1 && frame) return
      for (const a of icon.getAnimations({ subtree: true }))
        if (a instanceof Animation && a.constructor === Animation) a.cancel()
      if (i === 0) fileAway(icon)
      if (i === 1) sign(icon)
      if (i === 3) check(icon)
    }
    icon.addEventListener(
      'pointerenter',
      (e) => {
        if (e.pointerType !== 'touch') {
          over = true
          sync()
        }
      },
      { signal },
    )
    icon.addEventListener(
      'pointerleave',
      () => {
        over = false
        sync()
      },
      { signal },
    )
    icon.addEventListener(
      'focus',
      () => {
        focus = icon.matches(':focus-visible')
        sync()
      },
      { signal },
    )
    icon.addEventListener(
      'blur',
      () => {
        focus = false
        sync()
      },
      { signal },
    )
  })
  return stop
}
