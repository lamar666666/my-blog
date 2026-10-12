<script setup lang="ts">
import { ref, onMounted, computed } from 'vue'
import { ArrowUpRight, ArrowDown, Sparkles } from '@lucide/vue'
import { request } from '../api'
import type { Article, ArticlePage } from '../api'
import ArticleCard from '../components/ArticleCard.vue'
import ProfileCard from '../components/ProfileCard.vue'
import { useTheme } from '../stores/theme'
const theme=useTheme()
const articles=ref<Article[]>([]), selectedFeatured=ref<Article>(), loading=ref(true), error=ref('')
const featured=computed(()=>selectedFeatured.value||articles.value[0])
const rest=computed(()=>{
  const candidates=articles.value.filter(a=>a.id!==featured.value?.id)
  return [...candidates.filter(a=>a.category!==featured.value?.category),...candidates.filter(a=>a.category===featured.value?.category)].slice(0,2)
})
async function load(){ loading.value=true;error.value='';try{const [latest,selection]=await Promise.all([request<ArticlePage>('/articles?size=6'),request<ArticlePage>('/articles?featured=true&size=1')]);articles.value=latest.items;selectedFeatured.value=selection.items[0]}catch(e){error.value=(e as Error).message}finally{loading.value=false} }
onMounted(load)
</script>
<template><div class="shell home">
  <section class="hero">
    <div class="hero-copy"><div class="availability"><span class="status-dot"></span>持续探索，保持好奇 <Sparkles :size="12"/></div><h1>在代码与生活之间，<br>构建自己的宇宙<span class="lime-dot">。</span></h1><p class="hero-description">你好，欢迎来到我的数字花园。<br>这里记录技术、创造，以及日常里值得收藏的瞬间。</p><div class="hero-buttons"><RouterLink class="button primary" to="/articles">开始阅读 <ArrowUpRight :size="18"/></RouterLink><RouterLink class="button secondary" to="/about">认识一下我 <span class="tiny-arrow">→</span></RouterLink></div><div class="hero-caption"><span>DEVELOPER</span><i>/</i><span>BUILDER</span><i>/</i><span>EXPLORER</span></div></div>
    <div class="hero-visual"><img :src="theme.dark?'/images/island-night.png':'/images/island-hero.png'" alt="云海间的悬浮孤岛，岛上生长着一棵树" fetchpriority="high"><span class="visual-label top">+ &nbsp; DIGITAL GARDEN · 2026</span><span class="visual-label bottom">01 / A PLACE TO GROW</span><span class="visual-coordinates">CODE<br>IDEAS<br>LIFE<br>BEYOND <span></span></span></div>
  </section>
  <div class="hero-divider"><span>一点技术，一点生活，无限可能。</span><a href="#latest" aria-label="查看最近文章"><ArrowDown :size="15"/></a><span>SCROLL TO EXPLORE</span></div>
  <section id="latest" class="latest"><div class="section-heading"><h2>最近写下的 <span>LATEST STORIES</span></h2><div class="heading-rule"></div><RouterLink to="/articles">查看全部 <ArrowUpRight :size="17"/></RouterLink></div>
    <div v-if="loading" class="home-grid"><div class="skeleton article-skeleton"></div><div class="skeleton profile-skeleton"></div></div>
    <div v-else-if="error" class="notice panel"><p>{{ error }}</p><button class="button secondary" @click="load">重新加载</button></div>
    <div v-else class="home-grid"><div class="home-articles"><ArticleCard v-if="featured" :article="featured" featured/><div v-else class="notice panel">第一篇故事，正在路上。</div><div class="small-articles"><ArticleCard v-for="article in rest" :key="article.id" :article="article"/></div></div><ProfileCard/></div>
  </section>
  <section class="home-note"><span class="status-dot"></span><p>这个小岛还在生长。每一次记录，都是一颗新的种子。</p><span class="eyebrow">GROW AT YOUR OWN PACE</span></section>
</div></template>
