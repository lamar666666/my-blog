<script setup lang="ts">
import { ref, watch, onMounted, computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Search, ArrowLeft, ArrowRight } from '@lucide/vue'
import { request } from '../api'
import type { ArticlePage } from '../api'
import ArticleCard from '../components/ArticleCard.vue'
import TagFilter from '../components/TagFilter.vue'
const route=useRoute(),router=useRouter(),query=ref(String(route.query.q||'')),categories=ref<string[]>([]),tags=ref<string[]>([]),data=ref<ArticlePage>({items:[],total:0,page:1,size:9}),loading=ref(true),error=ref('')
const listState=computed(()=>JSON.stringify({query:String(route.query.q||''),category:String(route.query.category||''),tag:String(route.query.tag||''),page:String(data.value.page)}))
let sequence=0
async function load(){const current=++sequence;loading.value=true;error.value='';query.value=String(route.query.q||'');try{const params=new URLSearchParams({q:query.value,category:String(route.query.category||''),tag:String(route.query.tag||''),page:String(route.query.page||1),size:'9'});const result=await request<ArticlePage>('/articles?'+params);if(current===sequence)data.value=result}catch(e){if(current===sequence)error.value=(e as Error).message}finally{if(current===sequence)loading.value=false} }
function filter(category:string){router.push({path:'/articles',query:{...route.query,category:category||undefined,page:undefined}})}
function changeTag(tag:string){router.push({path:'/articles',query:{...route.query,tag:tag||undefined,page:undefined}})}
function search(){router.push({path:'/articles',query:{...route.query,q:query.value||undefined,page:undefined}})}
function page(value:number){router.push({query:{...route.query,page:value}})}
onMounted(async()=>{load();try{categories.value=await request<string[]>('/categories')}catch{};try{tags.value=await request<string[]>('/tags')}catch{}});watch(()=>route.query,load)
</script>

<style scoped>
.article-toolbar{position:relative;z-index:4}
</style>
<template><div class="shell page-view" :data-assistant-search="!loading&&!error?String(route.query.q||''):undefined" :data-assistant-list="!loading&&!error?listState:undefined" :data-assistant-candidates="!loading&&!error?JSON.stringify(data.items.map(a=>({slug:a.slug,title:a.title}))):undefined"><div v-reveal class="page-heading journal-heading"><div class="journal-topline"><span class="eyebrow">技术笔记</span><span class="journal-edition"><span class="status-dot"></span>全栈 / AI</span></div><h1><span class="editorial-emphasis">技术文章</span><span class="lime-dot">。</span></h1><p>后端、前端、AI 应用与部署。</p><div class="heading-motif" aria-hidden="true"><span class="motif-ring"></span><span class="motif-ring"></span><span class="motif-ring"></span><span class="motif-center">✳</span><span class="motif-caption">全栈 / AI</span></div></div><div v-reveal="100" class="article-toolbar"><div class="filter-tabs"><button :class="{active:!route.query.category}" @click="filter('')">全部文章</button><button v-for="category in categories" :key="category" :class="{active:route.query.category===category}" @click="filter(category)">{{ category }}</button></div><TagFilter :tags="tags" :model-value="String(route.query.tag||'' )" @change="changeTag"/><form class="inline-search" @submit.prevent="search"><Search :size="17"/><input v-model="query" aria-label="搜索文章" placeholder="搜索标题或标签"><button type="submit" aria-label="提交搜索"><ArrowRight :size="17"/></button></form></div><div class="listing-caption"><span>{{ loading?'正在寻找…':`${data.total} 篇记录` }}</span><span></span></div><div v-if="loading" class="article-grid"><div v-for="n in 3" :key="n" class="skeleton listing-skeleton"></div></div><div v-else-if="error" class="notice panel"><p>{{ error }}</p><button class="button secondary" @click="load">重新加载</button></div><div v-else-if="!data.items.length" class="empty-state panel"><Search :size="32"/><h2>没有匹配的文章</h2><p>换个关键词，或回到全部文章看看。</p><button class="button primary" @click="router.push('/articles')">查看全部文章</button></div><div v-else class="article-grid"><ArticleCard v-for="(article,index) in data.items" :key="article.id" :article="article" :order="index%3" :term="String(route.query.q||'')"/></div><div v-if="data.total>data.size" class="pagination"><button class="button secondary" :disabled="data.page<=1" @click="page(data.page-1)"><ArrowLeft :size="16"/>上一页</button><span>{{ data.page }} / {{ Math.ceil(data.total/data.size) }}</span><button class="button secondary" :disabled="data.page*data.size>=data.total" @click="page(data.page+1)">下一页<ArrowRight :size="16"/></button></div></div></template>
