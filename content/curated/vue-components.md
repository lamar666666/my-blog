## 状态归属

可编辑数据由父组件或明确的 store 管理，展示组件通过 props 读取，通过事件请求修改。不要让多个组件各保存一份需要同步的文章对象。

```vue
<script setup lang="ts">
defineProps<{ title: string; disabled?: boolean }>()
const emit = defineEmits<{ save: [] }>()
</script>

<template>
  <section>
    <h2>{{ title }}</h2>
    <button :disabled="disabled" @click="emit('save')">保存</button>
  </section>
</template>
```

父组件决定如何调用 API、处理失败和更新文章。子组件不需要知道数据库或登录凭据。

## 输入与派生值

标题、正文是输入状态；字数、能否保存是 computed；网络请求属于副作用。不要用 watch 维护本来可以直接计算的值。

## 组件边界

文章卡片负责封面、标题、摘要与跳转。列表页负责查询、筛选、分页和加载状态。编辑页负责输入与保存。按变化原因拆分，避免为很小的静态片段建立大量包装组件。

## 列表与请求

使用稳定的文章 ID 作为 key。查询条件变化后处理旧请求，避免过期结果覆盖新列表。加载、空结果和失败分别显示，不将接口失败伪装成空列表。

## 交互检查

按钮应可通过键盘操作，图片预留比例，错误信息说明下一步操作。组件卸载后清理事件、计时器和未完成的动画帧。

## 参考

- [Vue：Props](https://vuejs.org/guide/components/props.html)
- [Vue：Component Events](https://vuejs.org/guide/components/events.html)
