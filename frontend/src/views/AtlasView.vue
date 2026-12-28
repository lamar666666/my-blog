<script setup lang="ts">
import { ref, onMounted } from 'vue'
import { request } from '../api'
import type { ArticlePage } from '../api'
import IslandMap from '../components/IslandMap.vue'
interface AtlasGraph { nodes: { slug: string; title: string; category: string }[]; edges: { source: string; target: string; weight: number; reason: string }[]; routes: { title: string; slugs: string[] }[] }
const data = ref<ArticlePage>({ items: [], total: 0, page: 1, size: 30 }), loading = ref(true), error = ref(''), graph = ref<AtlasGraph | null>(null)
async function load() {
  loading.value = true; error.value = ''
  try {
    const [articles, relations] = await Promise.all([request<ArticlePage>('/articles?size=30'), request<AtlasGraph>('/atlas/graph').catch(() => null)])
    data.value = articles
    graph.value = relations
  }
  catch (e) { error.value = (e as Error).message }
  finally { loading.value = false }
}
onMounted(load)
</script>
<template>
  <div class="shell page-view atlas-page">
    <div v-reveal class="page-heading">
      <span class="eyebrow">岛图</span>
      <h1>文章住在一座岛上<span class="lime-dot">。</span></h1>
      <p>每个标记是一篇笔记，落在它所属的地貌里：前端在林间，后端聚成村落，数据沉在矿洞，运维停靠码头。点标记可以登岛阅读。</p>
    </div>
    <div v-if="loading" class="skeleton atlas-skeleton"></div>
    <div v-else-if="error" class="notice panel"><p>{{ error }}</p><button class="button secondary" @click="load">重新加载</button></div>
    <IslandMap v-else :articles="data.items" :total="data.total" :graph="graph || undefined" />
  </div>
</template>
<style scoped>
.atlas-skeleton{height:min(60vw,640px);border-radius:18px}
</style>
