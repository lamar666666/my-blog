/* 孤岛 · lamar：离线阅读缓存 + 评论推送 */
const VERSION = 'island-v4'
const SHELL = [
  '/', '/index.html', '/favicon.svg', '/manifest.webmanifest',
  '/images/island-hero.webp', '/images/island-night.webp'
]

self.addEventListener('install', event => {
  event.waitUntil(
    caches.open(VERSION).then(cache => cache.addAll(SHELL)).catch(() => {}).then(() => self.skipWaiting())
  )
})

self.addEventListener('activate', event => {
  event.waitUntil(
    caches.keys()
      .then(keys => Promise.all(keys.filter(key => key !== VERSION).map(key => caches.delete(key))))
      .then(() => self.clients.claim())
  )
})

self.addEventListener('fetch', event => {
  const request = event.request
  if (request.method !== 'GET') return
  const url = new URL(request.url)
  if (url.origin !== self.location.origin) return

  // 页面导航：网络优先，离线回退到缓存的单页外壳
  if (request.mode === 'navigate') {
    event.respondWith(
      fetch(request)
        .then(response => {
          if (response.ok) {
            const copy = response.clone()
            caches.open(VERSION).then(cache => cache.put('/index.html', copy)).catch(() => {})
          }
          return response
        })
        .catch(async () => (await caches.match('/index.html')) || (await caches.match('/')) || Response.error())
    )
    return
  }

  // 公开读取接口：网络优先，离线回退缓存（不缓存后台/鉴权接口）
  if (url.pathname.startsWith('/api/')) {
    if (!/^\/api\/(articles|tags|categories|atlas)/.test(url.pathname)) return
    event.respondWith(
      fetch(request)
        .then(response => {
          if (response.ok) {
            const copy = response.clone()
            caches.open(VERSION).then(cache => cache.put(request, copy)).catch(() => {})
          }
          return response
        })
        .catch(async () => (await caches.match(request)) ||
          new Response(JSON.stringify({ message: '当前处于离线状态，暂时无法加载' }), { status: 503, headers: { 'Content-Type': 'application/json;charset=UTF-8' } }))
    )
    return
  }

  // 静态资源：缓存优先（带 hash 的资源与图片可离线使用）
  if (/\.(css|js|png|jpg|jpeg|webp|svg|woff2?|ttf|ico)$/.test(url.pathname) || url.pathname.startsWith('/assets/') || url.pathname.startsWith('/images/')) {
    event.respondWith(
      caches.match(request).then(cached => cached || fetch(request).then(response => {
        if (response.ok) {
          const copy = response.clone()
          caches.open(VERSION).then(cache => cache.put(request, copy)).catch(() => {})
        }
        return response
      }))
    )
  }
})

self.addEventListener('push', event => {
  let data = { title: '孤岛', body: '', url: '/' }
  try { if (event.data) data = { ...data, ...event.data.json() } } catch {}
  event.waitUntil(self.registration.showNotification(data.title, {
    body: data.body,
    icon: '/favicon.svg',
    badge: '/favicon.svg',
    data: { url: data.url }
  }))
})

self.addEventListener('notificationclick', event => {
  event.notification.close()
  const url = event.notification.data?.url || '/'
  event.waitUntil(clients.matchAll({ type: 'window', includeUncontrolled: true }).then(list => {
    for (const client of list) {
      if (new URL(client.url).pathname === url && 'focus' in client) return client.focus()
    }
    return clients.openWindow(url)
  }))
})
