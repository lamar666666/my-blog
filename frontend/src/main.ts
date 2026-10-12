import { createApp } from 'vue'
import { createPinia } from 'pinia'
import App from './App.vue'
import router from './router'
import './styles.css'
import './motion.css'
import { installMotion } from './motion/directives'
const app = createApp(App).use(createPinia()).use(router)
installMotion(app)
app.mount('#app')
