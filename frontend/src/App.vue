<script setup lang="ts">
import SiteHeader from './components/SiteHeader.vue'
import SiteFooter from './components/SiteFooter.vue'
import AmbientScene from './components/AmbientScene.vue'
import AiChat from './components/AiChat.vue'
</script>
<template><AmbientScene/><a class="skip-link" href="#main">跳到内容</a><SiteHeader/><main id="main"><RouterView v-slot="{Component,route}"><Transition name="page" mode="out-in"><component :is="Component" :key="route.path"/></Transition></RouterView></main><SiteFooter/><AiChat/></template>
