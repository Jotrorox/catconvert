const menu = document.querySelector('.menu')
const mobile = document.querySelector('#mobile-nav')
const access = document.querySelector('#access')
function setMenu(open) {
  menu.setAttribute('aria-expanded', open)
  mobile.hidden = !open
}
matchMedia('(max-width:900px)').addEventListener('change', () => setMenu(false))
document.addEventListener('click', (event) => {
  if (menu.contains(event.target)) {
    setMenu(mobile.hidden)
    return
  }
  setMenu(false)
  if (event.target.closest('[aria-controls="access"]')) access.showModal()
  if (event.target.closest('#close-access')) access.close()
  if (event.target === access) {
    const rect = access.getBoundingClientRect()
    if (
      event.clientX < rect.left ||
      event.clientX > rect.right ||
      event.clientY < rect.top ||
      event.clientY > rect.bottom
    )
      access.close()
  }
})
document.addEventListener('keydown', (event) => {
  if (event.key === 'Escape' && !mobile.hidden) {
    setMenu(false)
    menu.focus()
  }
})

const formats = document.querySelectorAll('[data-format]')
for (const button of formats) {
  button.addEventListener('click', () => {
    for (const option of formats) option.setAttribute('aria-pressed', option === button)
    document.querySelector('.format-info').textContent = button.dataset.format
  })
}

// One image moves from full bleed through the crop grid and phone to the saved print.
// The same scroll position always paints the same frame, including on the way back.
const stage = document.querySelector('.stage')
const story = document.querySelector('.story')
const shot = document.querySelector('.shot')
const photo = shot.querySelector('img')
const opening = document.querySelector('.opening')
const chapters = document.querySelectorAll('.chapters section')
const controls = document.querySelector('.story-controls')
const progress = document.querySelector('.story-track i')
const crop = document.querySelector('.crop-lines')
const device = document.querySelector('.device')
const size = document.querySelector('#file-size')
const slider = document.querySelector('.size-track i')
const border = document.querySelector('.print-border')
const saved = document.querySelector('.saved')
const simple = matchMedia('(prefers-reduced-motion: reduce), (max-height: 560px)')
const clamp = (t) => Math.max(0, Math.min(1, t))
const blend = (from, to, t) => from + (to - from) * t
const move = (x, y, scale) => `translate3d(${x}px,${y}px,0) scale(${scale})`
function show(el, opacity) {
  el.style.opacity = opacity
  el.inert = opacity < 0.5
  el.style.pointerEvents = opacity < 0.5 ? 'none' : 'auto'
}
let frame, lastProgress
function paint() {
  frame = 0
  if (simple.matches) return
  const w = stage.clientWidth,
    h = stage.clientHeight
  const small = w <= 740
  const t = clamp(-story.getBoundingClientRect().top / (story.offsetHeight - h)) * 3
  // Scrolling through the format guide and FAQ should leave the last frame alone.
  if (lastProgress === t) return
  lastProgress = t
  const range = (start, end) => clamp((t - start) / (end - start))
  function ease(start, end) {
    const f = range(start, end)
    return (1 - Math.cos(f * Math.PI)) * 0.5
  }
  const enter = ease(0.04, 0.82)
  const square = ease(0.64, 1.26)
  const shrink = ease(1.24, 1.94)
  const share = ease(2.2, 2.9)
  const editX = w * (small ? 0.5 : 0.29)
  const editY = h * (small ? 0.29 : 0.48)
  const x = blend(w / 2, editX, enter)
  const y = blend(h / 2, editY, enter)
  const cropSide = Math.min(w * (small ? 0.72 : 0.34), h * (small ? 0.37 : 0.6))
  const phoneScale = Math.min((w * 0.8) / 320, (h * (small ? 0.46 : 0.74)) / 640)
  const printScale = cropSide / 320
  const phoneAmount = shrink - share
  const photoW = blend(w, cropSide * blend(1.24, 1, square), enter)
  const photoH = blend(h, cropSide * blend(0.78, 1, square), enter)
  const width = blend(photoW, 272 * phoneScale, shrink) * (1 - share) + 296 * printScale * share
  const height = blend(photoH, 272 * phoneScale, shrink) * (1 - share) + 296 * printScale * share
  const midY = y - 86 * phoneScale * phoneAmount - 18 * printScale * share
  const scale = Math.max(width / w, height / h)
  const cover = Math.max(width / photo.offsetWidth, height / photo.offsetHeight)
  photo.style.transform = 'scale(' + cover / scale + ')'
  const insetX = Math.max(0, (w - width / scale) / 2)
  const insetY = Math.max(0, (h - height / scale) / 2)
  const tilt = -5 * share
  shot.style.transform = move(x - w / 2, midY - h / 2, scale) + ' rotate(' + tilt + 'deg)'
  shot.style.clipPath = `inset(${insetY}px ${insetX}px round ${(phoneAmount * 14) / scale}px)`
  shot.style.setProperty('--shade', 1 - enter)
  crop.style.transform = `translate3d(${x - width / 2}px,${midY - height / 2}px,0) scale(${width / 300},${height / 300})`
  crop.style.opacity = range(0.36, 0.8) - range(1.2, 1.55)
  const deviceScale = phoneScale * (0.91 + 0.09 * phoneAmount)
  device.style.transform = move(editX - 160 * deviceScale, editY - 320 * deviceScale, deviceScale)
  device.style.opacity = range(1.42, 1.93) - range(2.22, 2.58)
  const amount = ease(1.57, 2.03)
  slider.style.transform = 'scaleX(' + blend(0.96, 0.43, amount) + ')'
  const kb = Math.round(blend(8400, 980, amount))
  const label = kb >= 1000 ? (kb / 1000).toFixed(1) + ' MB' : kb + ' KB'
  if (size.textContent !== label) size.textContent = label
  border.style.transform = move(editX, editY, printScale) + ' rotate(' + tilt + 'deg) translate(-50%,-50%)'
  border.style.opacity = range(2.45, 2.86)
  const labelScale = Math.min(1.18, printScale)
  saved.style.transform = move(editX - 76 * labelScale, editY + printScale * (166 - 38 * share), labelScale)
  saved.style.opacity = range(2.68, 2.98)
  show(opening, 1 - range(0, 0.35))
  opening.style.transform = 'translateY(' + -45 * enter + 'px)'
  show(controls, range(0.43, 0.75))
  progress.style.transform = 'scaleX(' + t / 3 + ')'
  chapters.forEach((section, i) => {
    const start = range(0.52 + i, 0.86 + i)
    const end = range(1.21 + i, 1.48 + i)
    show(section, start - end)
    section.style.transform = `translateY(${small ? '0%' : '-50%'}) translateY(${(1 - start - end) * 42}px)`
  })
}
function invalidate() {
  if (!frame) frame = requestAnimationFrame(paint)
}
function mode() {
  lastProgress = undefined
  if (simple.matches) {
    for (const el of stage.querySelectorAll('[style], [inert]')) {
      el.removeAttribute('style')
      el.inert = false
    }
  } else invalidate()
}
window.addEventListener('scroll', invalidate, { passive: true })
new ResizeObserver(() => {
  lastProgress = undefined
  invalidate()
}).observe(stage)
simple.addEventListener('change', mode)
mode()
