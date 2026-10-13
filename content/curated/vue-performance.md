## 优化顺序

Vue 页面性能问题分为两类：首屏加载慢、交互更新慢。先定位瓶颈，再修改对应环节。

- 首屏：检查 HTML、JavaScript、图片和接口的加载时间。
- 交互：检查主线程长任务、组件重复更新、搜索请求竞争。
- 使用生产构建测量，固定网络条件和缓存状态；记录多次结果的中位数。

## 路由懒加载

把页面组件声明为动态导入。后台编辑器及其 Markdown、高亮依赖不应进入首页入口。

```typescript
import { createRouter, createWebHistory } from 'vue-router'

export const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', component: () => import('./views/HomeView.vue') },
    { path: '/articles', component: () => import('./views/ArticlesView.vue') },
    { path: '/admin', component: () => import('./views/AdminView.vue') }
  ]
})
```

执行 `npm run build` 后检查产物，再从 Network 面板确认首页实际下载的资源。公共依赖可能进入共享块，动态导入不保证所有依赖都完全隔离。

高亮库按需注册语言，不加载整套语言定义；新增依赖前比较构建体积，而不是只看 npm 包的下载量。

## 封面图片

列表使用缩略图，详情页使用较大图片。CSS 缩小显示尺寸不会减少原图下载量。

```html
<img
  src="/images/cover-640.webp"
  srcset="/images/cover-640.webp 640w, /images/cover-1280.webp 1280w"
  sizes="(max-width: 600px) 100vw, 400px"
  width="640"
  height="400"
  loading="lazy"
  alt="文章封面"
/>
```

示例要求先生成两种尺寸的文件。首屏主图应优先加载，屏外卡片可以懒加载。设置宽高或 `aspect-ratio`，避免图片加载后造成布局偏移。

## 搜索请求竞争

用户连续搜索 A、B 时，A 的响应可能更晚返回。只允许最新请求更新列表。

```typescript
let latest = 0

async function search(keyword: string) {
  const current = ++latest
  const response = await fetch('/api/articles?q=' + encodeURIComponent(keyword))
  if (!response.ok) throw new Error(`搜索失败：${response.status}`)
  const result = await response.json()
  if (current !== latest) return
  return result
}
```

请求序号解决结果覆盖问题；防抖减少请求频率；AbortController 取消旧请求。三者作用不同。组件卸载后也应避免继续写入状态。

## 组件更新

向卡片传入它需要的状态。例如选中状态由父组件计算后传入布尔值，避免所有卡片都依赖一个不断变化的全局选中 ID。

大列表再考虑虚拟滚动。十几张文章卡片通常不需要额外引入虚拟列表组件。动画优先使用 transform、opacity，避免连续修改布局尺寸。

## 验证

在同样的数据、网络和视口下比较修改前后结果：

1. 首页是否减少了不必要的下载与执行。
2. 主图是否清晰，页面是否发生布局偏移。
3. 连续搜索时是否出现旧结果覆盖。
4. 错误、空结果和键盘操作是否仍正常。

性能数据必须来自实际测量。本文未提供基准测试数值。

## 参考

- [Vue：Performance](https://vuejs.org/guide/best-practices/performance.html)
