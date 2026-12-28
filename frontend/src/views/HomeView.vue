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
const period=ref<'dawn'|'day'|'dusk'|'night'>('day')
function computePeriod(){const h=new Date().getHours();period.value=h>=5&&h<8?'dawn':h>=8&&h<17?'day':h>=17&&h<20?'dusk':'night'}
const hero=ref<HTMLElement>(), heroVisual=ref<HTMLElement>()
useHeroMotion(hero,heroVisual)
const articles=ref<Article[]>([]), selectedFeatured=ref<Article>(), loading=ref(true), error=ref('')
const featured=computed(()=>selectedFeatured.value||articles.value[0])
const rest=computed(()=>{
  const candidates=articles.value.filter(a=>a.id!==featured.value?.id)
  return [...candidates.filter(a=>a.category!==featured.value?.category),...candidates.filter(a=>a.category===featured.value?.category)].slice(0,2)
})
async function load(){ loading.value=true;error.value='';try{const [latest,selection]=await Promise.all([request<ArticlePage>('/articles?size=6'),request<ArticlePage>('/articles?featured=true&size=1')]);articles.value=latest.items;selectedFeatured.value=selection.items[0]}catch(e){error.value=(e as Error).message}finally{loading.value=false} }
onMounted(()=>{computePeriod();load()})
</script>
<template><div class="shell home">
  <section ref="hero" class="hero" :data-period="period">
    <div class="hero-copy"><div v-reveal class="availability"><span class="status-dot"></span>全栈 · AI 应用 · 工程实践 <Sparkles :size="12"/></div><h1 v-reveal="80">全栈开发<br>与<span class="editorial-emphasis">AI 应用</span><span class="lime-dot">。</span></h1><p v-reveal="160" class="hero-description">写后端也写前端，最近在把大模型接进真实产品。<br>记录实现、排障和部署。</p><div v-reveal="220" class="hero-buttons"><RouterLink class="button primary" to="/articles">开始阅读 <ArrowUpRight :size="18"/></RouterLink><RouterLink class="button secondary" to="/about">关于作者 <span class="tiny-arrow">→</span></RouterLink></div><div v-reveal="280" class="hero-caption"><span>全栈</span><i>/</i><span>AI 应用</span><i>/</i><span>工程实践</span></div></div>
    <div ref="heroVisual" class="hero-visual"><div class="hero-orbit orbit-one" aria-hidden="true"></div><div class="hero-orbit orbit-two" aria-hidden="true"></div><img :key="(theme.dark||period==='night')?'night':'day'" :src="(theme.dark||period==='night')?'/images/island-night.webp':'/images/island-hero.webp'" alt="云海间的悬浮孤岛，岛上生长着一棵树" fetchpriority="high"/><div class="hero-mist" aria-hidden="true"><i></i><i></i></div><span class="visual-label top">+ &nbsp; LAMAR / 技术笔记</span><span class="visual-label bottom">全栈 · AI · 工程实践</span><span class="visual-coordinates">后端<br>前端<br>AI<br>部署 <span></span></span></div>
  </section>
  <div class="hero-divider"><span>文章与项目记录</span><a href="#latest" aria-label="查看最近文章"><ArrowDown :size="15"/></a><span>向下滚动</span></div>
  <section id="latest" class="latest"><div v-reveal class="section-heading"><h2>最新文章</h2><div class="heading-rule"></div><RouterLink to="/articles">查看全部 <ArrowUpRight :size="17"/></RouterLink></div>
    <div v-if="loading" class="home-grid"><div class="skeleton article-skeleton"></div><div class="skeleton profile-skeleton"></div></div>
    <div v-else-if="error" class="notice panel"><p>{{ error }}</p><button class="button secondary" @click="load">重新加载</button></div>
    <div v-else class="home-grid"><div class="home-articles"><ArticleCard v-if="featured" :article="featured" featured/><div v-else class="notice panel">暂无已发布文章</div><div class="small-articles"><ArticleCard v-for="(article,index) in rest" :key="article.id" :article="article" :order="index+1"/></div></div><ProfileCard v-reveal="160"/></div>
  </section>

</div></template>
