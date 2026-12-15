<script setup>
defineProps({
  text: {
    type: String,
    default: '正在加载…'
  }
})
</script>

<template>
  <div class="loading-state" role="status">
    <span class="spinner" />
    <span>{{ text }}</span>
  </div>
</template>
