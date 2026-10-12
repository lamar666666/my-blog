<script setup lang="ts">
import { ref,onMounted } from 'vue'
import { ArrowUpRight, Leaf } from '@lucide/vue'
import { request,dateLabel } from '../api'
import type { ArticlePage,Article } from '../api'
const notes=ref<Article[]>([]),loading=ref(true),error=ref('')
async function load(){loading.value=true;error.value='';try{notes.value=(await request<ArticlePage>('/articles?category='+encodeURIComponent('生活随记')+'&size=30')).items}catch(e){error.value=(e as Error).message}finally{loading.value=false}}
onMounted(load)
</script>
<template><div class="shell page-view notes-page"><div class="page-heading"><span class="eyebrow">LITTLE MOMENTS, BIG MEANING</span><h1>生活的，切片<span class="lime-dot">。</span></h1><p>一些尚未整理成答案的想法，一些值得收藏的小事。</p></div><div v-if="loading" class="skeleton detail-skeleton"></div><div v-else-if="error" class="notice panel"><p>{{ error }}</p><button class="button secondary" @click="load">重试</button></div><div v-else-if="!notes.length" class="empty-state panel"><Leaf/><h2>等待一颗新的种子</h2><p>发布分类为「生活随记」的文章，它就会出现在这里。</p></div><div v-else class="notes-timeline"><RouterLink v-for="note in notes" :key="note.id" :to="'/articles/'+note.slug" class="note-item"><div class="note-date"><span class="status-dot"></span>{{ dateLabel(note.publishedAt) }}</div><article class="panel"><div class="section-line"><span class="category-dot">{{ note.category }}</span><ArrowUpRight :size="20"/></div><h2>{{ note.title }}</h2><p>{{ note.excerpt }}</p><img v-if="note.cover" :src="note.cover" :alt="note.title" loading="lazy"><span class="text-link">读完这个故事 <ArrowUpRight :size="15"/></span></article></RouterLink></div><div class="notes-signoff">不急着抵达，也不错。</div></div></template>
