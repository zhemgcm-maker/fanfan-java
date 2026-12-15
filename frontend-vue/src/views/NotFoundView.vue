<script setup>
import { useRouter } from 'vue-router'

const router = useRouter()
</script>

<template>
  <main class="page-shell not-found-page">
    <div class="empty-state">
      <div class="empty-icon">🍽</div>
      <strong>这页菜单不存在</strong>
      <p>地址可能写错了，或者页面已经移动。</p>
      <button type="button" class="primary-action inline-action" @click="router.push('/')">
        回到推荐
      </button>
    </div>
  </main>
</template>
