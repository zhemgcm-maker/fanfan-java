<script setup>
import { RouterLink } from 'vue-router'
import FanfanFace from './FanfanFace.vue'

const items = [
  { to: '/', icon: '🍜', label: '推荐' },
  { to: '/ai', face: true, label: '饭饭AI' },
  { to: '/discover', icon: '🧾', label: '发现美食' },
  { to: '/me', icon: '👤', label: '我的' }
]
</script>

<template>
  <nav class="bottom-nav" aria-label="主导航">
    <RouterLink
      v-for="item in items"
      :key="item.to"
      :to="item.to"
      class="bottom-nav-item"
      :class="{ active: $route.path === item.to }"
    >
      <FanfanFace v-if="item.face" class="bottom-nav-face" />
      <span v-else class="bottom-nav-icon">{{ item.icon }}</span>
      <span>{{ item.label }}</span>
    </RouterLink>
  </nav>
</template>
