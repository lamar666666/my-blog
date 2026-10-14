import { createRouter, createWebHistory } from 'vue-router'
import { track } from './api'
const router = createRouter({ history: createWebHistory(), scrollBehavior(to) { return to.hash ? { el: to.hash, top: 100, behavior: window.matchMedia('(prefers-reduced-motion: reduce)').matches ? 'auto' : 'smooth' } : { top: 0 } }, routes: [
  { path: '/', component: () => import('./views/HomeView.vue') },
  { path: '/articles', component: () => import('./views/ArticlesView.vue') },
  { path: '/articles/:slug', component: () => import('./views/ArticleView.vue') },
  { path: '/atlas', component: () => import('./views/AtlasView.vue') },
  { path: '/roundtable', component: () => import('./views/RoundtableView.vue') },
  { path: '/projects', component: () => import('./views/ProjectsView.vue') },
  { path: '/notes', component: () => import('./views/NotesView.vue') },
  { path: '/about', component: () => import('./views/AboutView.vue') },
  { path: '/admin', component: () => import('./views/AdminView.vue') },
  { path: '/admin/assistant', component: () => import('./views/AssistantTraceView.vue') },
  { path: '/:pathMatch(.*)*', component: () => import('./views/NotFoundView.vue') }
] })
const CHUNK_KEY = 'chunk-reload'
router.onError((error, to) => {
  if (sessionStorage.getItem(CHUNK_KEY)) { console.warn('route load failed:', error); return }
  sessionStorage.setItem(CHUNK_KEY, '1')
  location.assign(to.fullPath)
})
router.afterEach(to => { sessionStorage.removeItem(CHUNK_KEY); if (!to.path.startsWith('/admin')) track(to.path) })
export default router
