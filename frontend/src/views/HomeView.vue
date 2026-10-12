<script setup lang="ts">
import { ref, onMounted, computed } from 'vue'
import { ArrowUpRight, ArrowDown, Sparkles } from '@lucide/vue'
import { request } from '../api'
import type { Article, ArticlePage } from '../api'
import ArticleCard from '../components/ArticleCard.vue'
import ProfileCard from '../components/ProfileCard.vue'
import { useTheme } from '../stores/theme'
import { useHeroMotion } from '../motion/useHeroMotion'
const theme=useTheme()
const hero=ref<HTMLElement>(), heroVisual=ref<HTMLElement>()
useHeroMotion(hero,heroVisual)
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
  <section ref="hero" class="hero">
    <div class="hero-copy"><div v-reveal class="availability"><span class="status-dot"></span>持续探索，保持好奇 <Sparkles :size="12"/></div><h1 v-reveal="80">在代码与生活之间，<br>构建自己的<span class="editorial-emphasis">宇宙</span><span class="lime-dot">。</span></h1><p v-reveal="160" class="hero-description">你好，欢迎来到我的数字花园。<br>这里记录技术、创造，以及日常里值得收藏的瞬间。</p><div v-reveal="220" class="hero-buttons"><RouterLink class="button primary" to="/articles">开始阅读 <ArrowUpRight :size="18"/></RouterLink><RouterLink class="button secondary" to="/about">认识一下我 <span class="tiny-arrow">→</span></RouterLink></div><div v-reveal="280" class="hero-caption"><span>DEVELOPER</span><i>/</i><span>BUILDER</span><i>/</i><span>EXPLORER</span></div></div>
    <div ref="heroVisual" class="hero-visual"><div class="hero-orbit orbit-one" aria-hidden="true"></div><div class="hero-orbit orbit-two" aria-hidden="true"></div><Transition name="hero-image" mode="out-in"><img :key="theme.dark?'night':'day'" :src="theme.dark?'/images/island-night.png':'/images/island-hero.png'" alt="云海间的悬浮孤岛，岛上生长着一棵树" fetchpriority="high"/></Transition><span class="visual-label top">+ &nbsp; DIGITAL GARDEN · 2026</span><span class="visual-label bottom">01 / A PLACE TO GROW</span><span class="visual-coordinates">CODE<br>IDEAS<br>LIFE<br>BEYOND <span></span></span></div>
  </section>
  <div class="hero-divider"><span>一点技术，一点生活，无限可能。</span><a href="#latest" aria-label="查看最近文章"><ArrowDown :size="15"/></a><span>SCROLL TO EXPLORE</span></div>
  <section id="latest" class="latest"><div v-reveal class="section-heading"><h2>最近写下的 <span>LATEST STORIES</span></h2><div class="heading-rule"></div><RouterLink to="/articles">查看全部 <ArrowUpRight :size="17"/></RouterLink></div>
    <div v-if="loading" class="home-grid"><div class="skeleton article-skeleton"></div><div class="skeleton profile-skeleton"></div></div>
    <div v-else-if="error" class="notice panel"><p>{{ error }}</p><button class="button secondary" @click="load">重新加载</button></div>
    <div v-else class="home-grid"><div class="home-articles"><ArticleCard v-if="featured" :article="featured" featured/><div v-else class="notice panel">第一篇故事，正在路上。</div><div class="small-articles"><ArticleCard v-for="(article,index) in rest" :key="article.id" :article="article" :order="index+1"/></div></div><ProfileCard v-reveal="160"/></div>
  </section>
  <section class="home-note"><span class="status-dot"></span><p>这个小岛还在生长。每一次记录，都是一颗新的种子。</p><span class="eyebrow">GROW AT YOUR OWN PACE</span></section>
</div></template>
