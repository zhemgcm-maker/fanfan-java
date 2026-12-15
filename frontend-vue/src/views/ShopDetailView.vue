<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import EmptyState from '../components/EmptyState.vue'
import LoadingState from '../components/LoadingState.vue'
import { catalogState, loadShops } from '../stores/catalog'
import { notify } from '../stores/toast'

const route = useRoute()
const router = useRouter()
const query = ref('')

const shop = computed(
  () => catalogState.shops.find((item) => String(item.id) === String(route.params.shopId)) || null
)

const groups = computed(() => {
  if (!shop.value) {
    return []
  }
  const q = query.value.trim().toLowerCase()
  const filtered = (shop.value.menu || []).filter((item) => {
    if (!q) {
      return true
    }
    return [item.name, item.cat, item.kbName]
      .filter(Boolean)
      .join(' ')
      .toLowerCase()
      .includes(q)
  })
  const grouped = new Map()
  for (const item of filtered) {
    const category = item.cat || '其他'
    if (!grouped.has(category)) {
      grouped.set(category, [])
    }
    grouped.get(category).push(item)
  }
  return [...grouped.entries()]
})

onMounted(async () => {
  await loadShops().catch((error) => notify(error.message, 'error'))
})
</script>

<template>
  <main class="page-shell detail-page">
    <header class="detail-header">
      <button type="button" class="back-button" @click="router.back()">‹ 返回</button>
      <span class="eyebrow">完整菜单</span>
    </header>

    <LoadingState v-if="catalogState.loading" text="正在读取菜单…" />

    <template v-else-if="shop">
      <section class="shop-detail-hero">
        <div class="shop-avatar large">🍽</div>
        <div>
          <h1>{{ shop.name }}</h1>
          <p>
            {{ shop.campus || shop.city }}
            <template v-if="shop.canteen"> · {{ shop.canteen }}</template>
            <template v-if="shop.floor"> · {{ shop.floor }}</template>
          </p>
          <div class="shop-card-meta">
            <span>{{ shop.cuisine || '综合' }}</span>
            <span>{{ shop.menu?.length || 0 }} 道菜</span>
            <span>人均 ¥{{ shop.avg || '—' }}</span>
          </div>
        </div>
      </section>

      <div class="search-field">
        <span>🔍</span>
        <input v-model="query" type="search" placeholder="在这份菜单里搜菜名" />
      </div>

      <section v-for="[category, items] in groups" :key="category" class="menu-group">
        <div class="shop-group-head">
          <h2>{{ category }}</h2>
          <span>{{ items.length }} 道</span>
        </div>
        <div class="menu-list">
          <article v-for="(item, index) in items" :key="`${item.dishId}-${index}`" class="menu-row">
            <div>
              <strong>{{ item.name }}</strong>
              <p>{{ item.kbName && item.kbName !== item.name ? `库内菜名：${item.kbName}` : '价格以店内实际为准' }}</p>
            </div>
            <span>¥{{ item.price }}</span>
          </article>
        </div>
      </section>

      <EmptyState
        v-if="!groups.length"
        icon="🔍"
        title="这份菜单里没有相关菜"
        text="清空搜索词再试一次。"
      />
    </template>

    <EmptyState
      v-else
      icon="🚪"
      title="没有找到这个档口"
      text="可能已经被移除，返回发现美食重新选择。"
    >
      <button type="button" class="primary-action inline-action" @click="router.push('/discover')">
        返回发现美食
      </button>
    </EmptyState>
  </main>
</template>
