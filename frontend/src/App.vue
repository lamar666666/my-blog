<script setup lang="ts">
import SiteHeader from './components/SiteHeader.vue'
import SiteFooter from './components/SiteFooter.vue'
import AmbientScene from './components/AmbientScene.vue'
import AmbientSound from './components/AmbientSound.vue'
import AiChat from './components/AiChat.vue'
</script>
<template><AmbientScene/><a class="skip-link" href="#main">跳到内容</a><SiteHeader/><main id="main"><RouterView v-slot="{Component,route}"><component :is="Component" :key="route.path"/></RouterView></main><SiteFooter/><AiChat/><AmbientSound/></template>
