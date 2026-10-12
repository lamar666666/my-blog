import type { App, ObjectDirective } from 'vue'
import { tiltFromPoint } from './geometry'

let observer: IntersectionObserver | undefined
const revealCleanup = new WeakMap<HTMLElement, () => void>()
const tiltCleanup = new WeakMap<HTMLElement, () => void>()
const revealTimers = new WeakMap<Element, number>()

const reveal: ObjectDirective<HTMLElement, number | undefined> = {
  mounted(el, binding) {
    const reduced = window.matchMedia('(prefers-reduced-motion: reduce)')
    if (reduced.matches || typeof IntersectionObserver === 'undefined') return
    const show = () => { clearTimeout(revealTimers.get(el)); el.style.setProperty('--reveal-delay','0ms'); el.classList.add('is-revealed'); observer?.unobserve(el) }
    el.style.setProperty('--reveal-delay', `${Math.max(0, Math.min(360, Number(binding.value) || 0))}ms`)
    try {
      observer ??= new IntersectionObserver(entries => {
        for (const entry of entries) if (entry.isIntersecting) {
          entry.target.classList.add('is-revealed')
          observer?.unobserve(entry.target)
          revealTimers.set(entry.target, window.setTimeout(() => {
            if (entry.target instanceof HTMLElement) entry.target.style.setProperty('--reveal-delay','0ms')
            revealTimers.delete(entry.target)
          }, 1100))
        }
      }, { threshold: 0.08, rootMargin: '0px 0px -16px 0px' })
      el.classList.add('reveal-ready')
      observer.observe(el)
    } catch { show() }
    const preference = () => { if (reduced.matches) show() }
    el.addEventListener('focusin', show)
    reduced.addEventListener('change', preference)
    revealCleanup.set(el, () => {
      observer?.unobserve(el)
      clearTimeout(revealTimers.get(el)); revealTimers.delete(el)
      el.removeEventListener('focusin', show)
      reduced.removeEventListener('change', preference)
    })
  },
  unmounted(el) { revealCleanup.get(el)?.(); revealCleanup.delete(el) }
}

const tilt: ObjectDirective<HTMLElement> = {
  mounted(el) {
    const fine = window.matchMedia('(hover: hover) and (pointer: fine)')
    const reduced = window.matchMedia('(prefers-reduced-motion: reduce)')
    let frame = 0
    let point = { x: 0, y: 0 }
    const reset = () => {
      cancelAnimationFrame(frame); frame = 0
      el.style.setProperty('--rotate-x', '0deg'); el.style.setProperty('--rotate-y', '0deg')
      el.style.setProperty('--shine', '0'); el.removeAttribute('data-tilting')
    }
    const move = (event: PointerEvent) => {
      if (!fine.matches || reduced.matches || event.pointerType === 'touch') return
      point = { x: event.clientX, y: event.clientY }
      if (frame) return
      frame = requestAnimationFrame(() => {
        frame = 0
        const value = tiltFromPoint(point, el.getBoundingClientRect())
        el.style.setProperty('--rotate-x', `${value.rotateX}deg`)
        el.style.setProperty('--rotate-y', `${value.rotateY}deg`)
        el.style.setProperty('--glow-x', `${value.glowX}%`)
        el.style.setProperty('--glow-y', `${value.glowY}%`)
        el.style.setProperty('--shine', '1'); el.setAttribute('data-tilting', '')
      })
    }
    el.addEventListener('pointermove', move, { passive: true })
    el.addEventListener('pointerleave', reset)
    fine.addEventListener('change', reset); reduced.addEventListener('change', reset)
    tiltCleanup.set(el, () => {
      reset(); el.removeEventListener('pointermove', move); el.removeEventListener('pointerleave', reset)
      fine.removeEventListener('change', reset); reduced.removeEventListener('change', reset)
    })
  },
  unmounted(el) { tiltCleanup.get(el)?.(); tiltCleanup.delete(el) }
}

export function installMotion(app: App) {
  app.directive('reveal', reveal)
  app.directive('tilt', tilt)
}
