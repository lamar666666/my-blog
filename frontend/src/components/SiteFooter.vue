<script setup lang="ts">import { ArrowUpRight } from '@lucide/vue'</script>
<template><footer class="site-footer shell"><div><RouterLink to="/" class="footer-brand">ISLAND.</RouterLink><p>在平凡的日常里，构建一些不平凡的东西。</p></div><div class="footer-right"><RouterLink to="/admin">管理小岛 <ArrowUpRight :size="14"/></RouterLink><span>© {{ new Date().getFullYear() }} ISLAND · 保持好奇</span></div></footer></template>
