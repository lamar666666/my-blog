> **技术实战笔记** · 原理参考：Vue 官方文档。案例、步骤与排查建议为本站编写，不是官方原文转载。更新于 2026-10-12。

## 从编辑表单开始理解响应式

想象一个编辑器：左边修改标题和正文，右边预览，下面显示字数和保存状态。一次输入应更新相关区域，但不应该把与这次输入无关的工作全部重新执行。

Vue 会把响应式数据的读取与后续更新联系起来。普通 `reactive` 对象的属性取到局部基础类型变量后，访问可能不再经过原对象的代理。[原理参考：Reactivity in Depth](https://vuejs.org/guide/extras/reactivity-in-depth.html)。下面通过表单观察具体行为。

## 实验一：解构出的标题为什么不跟着变

```typescript
import { reactive } from 'vue'

const form = reactive({ title: '第一篇文章', content: '' })
const { title } = form

form.title = '修改后的标题'
console.log(title)      // 第一篇文章
console.log(form.title) // 修改后的标题
```

这里的 `title` 是取值时得到的字符串。后来修改 `form.title`，不会把之前保存的字符串自动换成另一段文字。如果调试时只打印解构变量，可能误以为整个响应式状态都没有更新。

这里特指普通响应式对象，不应据此断言所有解构都会失去响应式，也不要直接套到编译器处理的组件 props 解构场景。阅读代码之前，先辨认面对的是普通 JavaScript 取值，还是带有编译处理的语法。

## 实验二：需要独立引用时，保留与属性的连接

需要把标题作为独立引用传递时，可以使用 `toRef`。这个引用仍与指定对象属性关联。[API 参考：Reactivity Utilities](https://vuejs.org/api/reactivity-utilities.html)

```typescript
import { reactive, toRef } from 'vue'

const form = reactive({ title: '未命名文章', content: '' })
const title = toRef(form, 'title')

title.value = '关于缓存的一些思考'
console.log(form.title) // 关于缓存的一些思考

form.title = '继续修改'
console.log(title.value) // 继续修改
```

这不意味着每个属性都必须转成 ref。如果表单只在当前组件使用，直接写 `form.title` 往往更清楚。抽象应该解决真实的传递和复用问题，而不是增加一层需要记住的新名字。

## 把派生显示与副作用分开

字数、标题是否为空、预览是否可用，都能从当前输入推导。相比再维护几个必须手动同步的变量，计算属性把关系表达得更直接。

```typescript
import { computed, reactive } from 'vue'

const form = reactive({ title: '', content: '' })
const characterCount = computed(() => form.content.trim().length)
const canSave = computed(() =>
  form.title.trim().length > 0 && form.content.trim().length > 0
)
```

发送保存请求、写入本地草稿则是副作用，会改变外部状态。[Vue 的侦听器文档](https://vuejs.org/guide/essentials/watchers.html)介绍这类场景与清理方式。本站建议先让派生值保持纯粹，再为副作用设计明确的触发时机。

## 给自动保存一个可解释的约定

自动保存至少需要回答：什么时候计时、连续输入是否重置、离开组件后是否还保存。下面只演示本地草稿和计时清理，不包含服务器写入。

```typescript
import { watch } from 'vue'

watch(
  () => [form.title, form.content] as const,
  ([title, content], _previous, onCleanup) => {
    const timer = setTimeout(() => {
      try {
        localStorage.setItem('article-draft', JSON.stringify({ title, content }))
      } catch {
        console.warn('本地草稿保存失败')
      }
    }, 800)
    onCleanup(() => clearTimeout(timer))
  }
)
```

在真实编辑器中，每篇文章需要独立草稿键。不要把所有编辑会话写进同一个键，让文章互相覆盖。还要告知用户草稿是否真正保存成功：本地存储失败不能继续显示“已保存”。

如果改成服务器自动保存，应增加版本或请求顺序约定，防止旧正文的请求最后完成，把较新的正文覆盖。计时器只控制触发频率，不能解决并发写入的一致性。

## 不要用 deep watch 包住整个世界

只是关心标题变化，就监听标题。把正文、上传状态、用户信息和巨大列表塞进一个深度监听，会让依赖边界不清楚。

排错时先缩小范围，只打印真正影响目标行为的字段，再逐个恢复功能。多个监听器互相修改状态，会形成很难追踪的同步链。深度监听也不能自动提供每次变化之前的独立对象快照，比较旧值时仍要注意引用关系。

## 网络响应的时序是另一层问题

响应式会让最新赋值更新页面，但不会替业务判断响应是否过期。先点文章 A，再点文章 B，如果 A 的请求最后返回，不加判断的赋值仍可能把页面换回 A。

为加载函数增加序号，或取消前一次请求，是需要另外处理的事情。数据“会更新”与更新“符合业务意图”要分别检查，不能把所有异步竞争都归咎于响应式系统。

## 让排错过程可以重复

状态不符合预期时，按顺序检查：原对象里的值是否正确；模板读取的是否仍是这个对象；计算属性是否读取必要依赖；副作用是否重复触发；旧请求是否覆盖新状态。

可以给每次操作加上文章 ID 与请求序号，观察问题发生在数据读取、派生计算，还是外部副作用。注意不要在日志中输出密码或完整私密正文。

## 一次练习的验收条件

完成一个小表单，测试连续修改标题、清空正文、恢复草稿、快速切换文章，以及在请求失败时重新保存。每一步都写出期望结果，而不是只检查“界面看起来会动”。

把这些关系整理清楚后，组件通常能回到简单结构：输入状态、派生显示、外部副作用。结构明确，功能增加时也更容易判断应该改哪一层。
