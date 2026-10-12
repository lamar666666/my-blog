import { defineStore } from 'pinia'
import { ref } from 'vue'
export const useTheme = defineStore('theme', () => {
  const dark = ref(document.documentElement.dataset.theme === 'dark')
  function toggle() {
    dark.value = !dark.value
    document.documentElement.dataset.theme = dark.value ? 'dark' : 'light'
    try { localStorage.setItem('island-theme', dark.value ? 'dark' : 'light') } catch { }
    document.querySelector('meta[name="theme-color"]')?.setAttribute('content', dark.value ? '#141814' : '#fafbf6')
  }
  return { dark, toggle }
})
