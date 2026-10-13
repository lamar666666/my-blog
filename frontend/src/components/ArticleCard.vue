<script setup lang="ts">
import { computed } from 'vue'
import { ArrowUpRight } from '@lucide/vue'
import type { Article } from '../api'
import { dateLabel, readingTime } from '../api'
const props = defineProps<{article:Article; featured?:boolean; order?:number; term?:string}>()
const highlighted = computed(() => {
  const s = props.article.snippet, t = (props.term||'').trim()
  if (!s) return ''
  const esc = s.replace(/[&<>"]/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;'}[c]!))
  if (!t) return esc
  const re = new RegExp(t.replace(/[.*+?^${}()|[\]\\]/g,'\\$&').replace(/[&<>"]/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;'}[c]!)), 'gi')
  return esc.replace(re, m => '<mark>'+m+'</mark>')
})
</script>
<template><RouterLink v-reveal="(order||0)*80" v-tilt :to="'/articles/'+article.slug" class="article-card panel motion-card" :class="{featured}"><div class="card-art"><img v-if="article.cover" :src="article.cover" :alt="article.title" loading="lazy"><div v-else class="cover-fallback"><span>LAMAR.</span><span>{{ article.category }}</span></div><span v-if="featured" class="featured-badge">精选文章</span><span class="card-explore">阅读文章 <ArrowUpRight :size="14"/></span></div><div class="card-body"><span class="category-dot">{{ article.category }}</span><h3>{{ article.title }}</h3><p v-if="highlighted" class="search-snippet" v-html="highlighted"></p><p v-else>{{ article.excerpt }}</p><div class="card-meta"><span>{{ dateLabel(article.publishedAt) }}</span><i>·</i><span>{{ readingTime(article) }} 分钟阅读</span><ArrowUpRight :size="19"/></div></div></RouterLink></template>
