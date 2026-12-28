import { createApp } from 'vue'
import { createPinia } from 'pinia'
import App from './App.vue'
import router from './router'
import './styles.css'
import './motion.css'
import { installMotion } from './motion/directives'
window.addEventListener('unhandledrejection', e => {
  const msg = String((e.reason && (e.reason.message || e.reason)) || '')
  if (/dynamically imported|loading chunk|failed to fetch/i.test(msg) && !sessionStorage.getItem('chunk-reload')) {
    sessionStorage.setItem('chunk-reload', '1')
    location.reload()
  }
})
const app = createApp(App).use(createPinia()).use(router)
installMotion(app)
app.mount('#app')
if ('serviceWorker' in navigator) {
  window.addEventListener('load', () => { navigator.serviceWorker.register('/sw.js').catch(() => {}) })
}
