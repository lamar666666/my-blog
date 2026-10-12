<script setup lang="ts">
import { ref, watch, nextTick, onMounted, onUnmounted } from 'vue'
import { useRouter } from 'vue-router'
import { Search, Moon, Sun, Menu, X, ArrowUpRight } from '@lucide/vue'
import { useTheme } from '../stores/theme'
const theme = useTheme(), router = useRouter(), menu = ref(false), searching=ref(false), query=ref('')
const scrolled=ref(false)
const searchInput=ref<HTMLInputElement>()
let previousFocus:HTMLElement|null=null
watch(searching,async open=>{
  if(open){previousFocus=document.activeElement instanceof HTMLElement?document.activeElement:null;await nextTick();searchInput.value?.focus()}
  else if(previousFocus?.isConnected){previousFocus.focus({preventScroll:true})}
})
function scroll(){scrolled.value=window.scrollY>24}
const links = [{to:'/',label:'首页'},{to:'/articles',label:'文章'},{to:'/projects',label:'项目'},{to:'/notes',label:'随记'},{to:'/about',label:'关于'}]
function search() { if(query.value.trim()) { router.push({path:'/articles',query:{q:query.value.trim()}}); searching.value=false; query.value='' } }
function key(e:KeyboardEvent) { if(e.key==='Escape') { searching.value=false;menu.value=false } if((e.metaKey||e.ctrlKey)&&e.key==='k'){e.preventDefault();searching.value=true} }
onMounted(()=>{window.addEventListener('keydown',key);window.addEventListener('scroll',scroll,{passive:true});scroll()});onUnmounted(()=>{window.removeEventListener('keydown',key);window.removeEventListener('scroll',scroll)})
</script>
<template>
  <div class="header-frame" :class="{scrolled}"><header class="site-header shell">
    <RouterLink class="brand" to="/" aria-label="ISLAND 首页"><svg viewBox="0 0 48 40" aria-hidden="true"><path d="M2 31l10-3 6-9 5-17 6 21 5-6 5 11 7 3z" fill="currentColor"/></svg><span>ISLAND<span class="brand-dot">.</span></span></RouterLink>
    <nav class="desktop-nav" aria-label="主导航"><RouterLink v-for="link in links" :key="link.to" :to="link.to" :class="{selected: link.to==='/' ? $route.path==='/' : $route.path.startsWith(link.to)}">{{ link.label }}</RouterLink></nav>
    <div class="header-actions"><button class="icon-button" aria-label="搜索文章" @click="searching=true"><Search :size="21"/></button><span class="action-divider"></span><button class="icon-button theme-button" :aria-label="theme.dark?'切换亮色模式':'切换暗黑模式'" @click="theme.toggle"><Transition name="theme-icon" mode="out-in"><component :is="theme.dark?Sun:Moon" :key="theme.dark?'sun':'moon'" :size="20"/></Transition></button><button class="icon-button menu-toggle" :aria-expanded="menu" aria-label="展开导航" @click="menu=!menu"><X v-if="menu"/><Menu v-else/></button></div>
  </header>
  <Transition name="menu"><nav v-if="menu" class="mobile-nav shell" aria-label="移动导航"><RouterLink v-for="link in links" :key="link.to" :to="link.to" @click="menu=false">{{ link.label }}<ArrowUpRight :size="17"/></RouterLink></nav></Transition></div>
  <Transition name="modal"><div v-if="searching" class="modal-backdrop" @click.self="searching=false"><section class="search-dialog panel" role="dialog" aria-modal="true" aria-label="搜索文章"><div class="section-line"><span class="eyebrow">FIND SOMETHING GOOD</span><button class="icon-button" aria-label="关闭搜索" @click="searching=false"><X :size="20"/></button></div><h2>在小岛上寻找</h2><form @submit.prevent="search"><label class="sr-only" for="site-search">关键词</label><input ref="searchInput" id="site-search" v-model="query" placeholder="搜索文章、技术或灵感…"><button class="button primary" type="submit">开始搜索 <Search :size="16"/></button></form><p class="muted">试试 Vue、Redis 或生活。按 Esc 关闭。</p></section></div></Transition>
</template>
