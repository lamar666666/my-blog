<script setup lang="ts">import { ArrowUpRight } from '@lucide/vue'</script>
<template><footer class="site-footer shell"><div><RouterLink to="/" class="footer-brand">LAMAR.</RouterLink><p>Java、Web 与数据库开发笔记。</p></div><div class="footer-right"><RouterLink to="/admin">文章管理 <ArrowUpRight :size="14"/></RouterLink><span>© {{ new Date().getFullYear() }} lamar</span></div></footer></template>
