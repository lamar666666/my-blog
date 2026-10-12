<script setup lang="ts">
const particles = Array.from({length:8},(_,index)=>({left:`${(index*17+11)%94}%`,top:`${(index*23+8)%90}%`,delay:`${index*-2}s`}))
</script>
<template><div class="ambient-scene" aria-hidden="true"><div class="ambient-halo halo-one"></div><div class="ambient-halo halo-two"></div><div class="ambient-grid"></div><span v-for="(particle,index) in particles" :key="index" class="ambient-particle" :style="{left:particle.left,top:particle.top,animationDelay:particle.delay}"></span></div></template>
