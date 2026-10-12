import { onMounted, onUnmounted } from 'vue'
import type { Ref } from 'vue'

export function useHeroMotion(section: Ref<HTMLElement | undefined>, visual: Ref<HTMLElement | undefined>) {
  let dispose = () => {}
  let removePreferences = () => {}
  onMounted(() => {
    const fine = window.matchMedia('(min-width: 801px) and (hover: hover) and (pointer: fine)')
    const reduced = window.matchMedia('(prefers-reduced-motion: reduce)')
    const setup = () => {
      dispose(); dispose = () => {}
      const root = section.value, art = visual.value
      if (!root || !art || !fine.matches || reduced.matches) return
      let frame = 0, x = 0, y = 0
      const update = () => {
        frame = 0
        art.style.setProperty('--hero-x', `${x * 11}px`)
        art.style.setProperty('--hero-y', `${y * 7}px`)
        art.style.setProperty('--hero-angle', `${x * 0.6}deg`)
        art.style.setProperty('--scroll-drift', `${Math.min(32, window.scrollY * 0.07)}px`)
      }
      const schedule = () => { if (!frame) frame = requestAnimationFrame(update) }
      const move = (event: PointerEvent) => {
        const rect = root.getBoundingClientRect()
        x = Math.max(-1, Math.min(1, (event.clientX - rect.left) / rect.width * 2 - 1))
        y = Math.max(-1, Math.min(1, (event.clientY - rect.top) / rect.height * 2 - 1))
        schedule()
      }
      const reset = () => { x = 0; y = 0; schedule() }
      root.addEventListener('pointermove', move, { passive: true }); root.addEventListener('pointerleave', reset)
      window.addEventListener('scroll', schedule, { passive: true }); schedule()
      dispose = () => {
        cancelAnimationFrame(frame)
        root.removeEventListener('pointermove', move); root.removeEventListener('pointerleave', reset)
        window.removeEventListener('scroll', schedule)
        for (const name of ['--hero-x','--hero-y','--hero-angle','--scroll-drift']) art.style.removeProperty(name)
      }
    }
    fine.addEventListener('change', setup); reduced.addEventListener('change', setup); setup()
    removePreferences = () => { fine.removeEventListener('change', setup); reduced.removeEventListener('change', setup) }
  })
  onUnmounted(() => { dispose(); removePreferences() })
}
