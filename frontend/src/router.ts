import { createRouter, createWebHistory } from 'vue-router'
import { track } from './api'
const router = createRouter({ history: createWebHistory(), scrollBehavior(to) { return to.hash ? { el: to.hash, top: 100, behavior: window.matchMedia('(prefers-reduced-motion: reduce)').matches ? 'auto' : 'smooth' } : { top: 0 } }, routes: [
  { path: '/', component: () => import('./views/HomeView.vue') },
  { path: '/articles', component: () => import('./views/ArticlesView.vue') },
  { path: '/articles/:slug', component: () => import('./views/ArticleView.vue') },
  { path: '/projects', component: () => import('./views/ProjectsView.vue') },
  { path: '/notes', component: () => import('./views/NotesView.vue') },
  { path: '/about', component: () => import('./views/AboutView.vue') },
  { path: '/admin', component: () => import('./views/AdminView.vue') },
  { path: '/:pathMatch(.*)*', component: () => import('./views/NotFoundView.vue') }
] })
router.onError((error, to) => {
  const key = 'chunk-reload:' + to.fullPath
  if (!sessionStorage.getItem(key)) {
    sessionStorage.setItem(key, '1')
    location.assign(to.fullPath)
  } else console.warn('route load failed:', error)
})
router.afterEach(to => { if (!to.path.startsWith('/admin')) track(to.path) })
export default router
