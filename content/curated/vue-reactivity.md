## reactive、ref 与 computed

- `reactive` 为对象提供响应式代理。
- `ref` 用于保存单个值，通过 `.value` 访问。
- `computed` 表示依赖其他状态的派生值。
- `watch` 用于响应变化并执行副作用，例如请求接口、保存草稿。

## 普通对象解构

解构 `reactive` 对象的基础类型属性，得到的是当时的值，后续访问不再经过原对象代理。

```typescript
import { reactive, toRef } from 'vue'

const form = reactive({ title: '旧标题' })
const { title: snapshot } = form
const title = toRef(form, 'title')

form.title = '新标题'
console.log(snapshot)    // 旧标题
console.log(title.value) // 新标题
```

需要保留关联时使用 `toRef`、`toRefs`，或直接访问 `form.title`。这条规则针对普通对象；Vue 3.5 的组件 props 解构有编译器处理，不能直接套用。

## 派生状态

表单字数、是否允许保存，应由当前输入计算，不要同时维护多份可变状态。

```typescript
import { reactive, computed } from 'vue'

const form = reactive({ title: '', content: '' })
const characters = computed(() => form.content.length)
const canSave = computed(() =>
  form.title.trim() !== '' && form.content.trim() !== ''
)
```

计算属性保持纯粹，不在其中发送请求或写入存储。

## 正确监听属性

```typescript
watch(() => form.title, title => {
  console.log('标题变化', title)
})
```

`watch(form.title, ...)` 传入的是字符串，不是响应式来源。监听多个字段可以使用 getter 数组；只有确实需要嵌套变化时才使用深度监听。

深度监听中的新旧值可能指向同一个对象，不能将它当成修改前后的独立快照。

## 延迟保存草稿

下面片段接续前面的 `form`，在停止输入 800ms 后保存当前草稿。变化或组件销毁时清理旧计时器。

```typescript
watch(
  () => [form.title, form.content] as const,
  ([title, content], _old, onCleanup) => {
    const timer = setTimeout(() => {
      try {
        localStorage.setItem('draft:article:42', JSON.stringify({ title, content }))
      } catch {
        console.error('草稿保存失败')
      }
    }, 800)
    onCleanup(() => clearTimeout(timer))
  }
)
```

实际应用用文章 ID 区分草稿。请求服务器自动保存时，还需处理版本或请求顺序，防止旧正文覆盖新正文。防抖只控制频率，不解决并发一致性。

## 排查顺序

1. 原始状态是否正确。
2. 模板是否读取了脱离代理的局部变量。
3. computed 是否读取了必要依赖。
4. 多个 watch 是否相互修改同一状态。
5. 旧网络响应是否覆盖了当前文章。

响应式不负责判断异步结果是否过期，切换文章时应取消旧请求或校验请求序号。

## 参考

- [Vue：Reactivity in Depth](https://vuejs.org/guide/extras/reactivity-in-depth.html)
- [Vue：Reactivity Utilities](https://vuejs.org/api/reactivity-utilities.html)
- [Vue：Watchers](https://vuejs.org/guide/essentials/watchers.html)
