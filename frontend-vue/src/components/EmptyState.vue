<script setup>
defineProps({
  icon: {
    type: String,
    default: '🍽'
  },
  title: {
    type: String,
    required: true
  },
  text: {
    type: String,
    default: ''
  }
})
</script>

<template>
  <div class="empty-state">
    <div class="empty-icon">{{ icon }}</div>
    <strong>{{ title }}</strong>
    <p v-if="text">{{ text }}</p>
    <slot />
  </div>
</template>
