<script setup>
import { onMounted } from 'vue'
import { RouterView, useRoute } from 'vue-router'
import BottomNav from './components/BottomNav.vue'
import { restoreSession } from './stores/session'
import { loadMeta, loadShops } from './stores/catalog'
import { dismissToast, toastState } from './stores/toast'

const route = useRoute()

onMounted(async () => {
  await Promise.allSettled([
    restoreSession(),
    loadMeta().then(() => loadShops())
  ])
})
</script>

<template>
  <div class="app-frame">
    <RouterView />
    <BottomNav v-if="!route.meta.hideNav" />
    <Transition name="toast">
      <button
        v-if="toastState.visible"
        class="toast-message"
        :class="`is-${toastState.kind}`"
        type="button"
        @click="dismissToast"
      >
        {{ toastState.message }}
      </button>
    </Transition>
  </div>
</template>
