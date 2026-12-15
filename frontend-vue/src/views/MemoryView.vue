<script setup>
import { computed, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import EmptyState from '../components/EmptyState.vue'
import { catalogState, loadDishes } from '../stores/catalog'
import { emptyProfile, session } from '../stores/session'
import { notify } from '../stores/toast'

const route = useRoute()
const router = useRouter()
const profile = computed(() => session.profile || emptyProfile())

const titles = {
  taste: '喜欢与不喜欢',
  banned: '被屏蔽的推荐',
  history: '最近吃过',
  rated: '我的评价'
}

const section = computed(() => String(route.params.section || 'taste'))
const title = computed(() => titles[section.value] || 'AI 记忆')

const dishNames = computed(
  () => new Map(catalogState.dishes.map((dish) => [String(dish.id), dish.name]))
)

function displayDish(id, fallback = '') {
  return dishNames.value.get(String(id)) || fallback || String(id)
}

const rows = computed(() => {
  if (section.value === 'taste') {
    return [
      ...Object.keys(profile.value.likes || {}).map((key) => ({
        icon: '❤️',
        title: displayDish(key, key),
        text: '喜欢'
      })),
      ...Object.keys(profile.value.dislikes || {}).map((key) => ({
        icon: '👎',
        title: displayDish(key, key),
        text: '不喜欢'
      }))
    ]
  }
  if (section.value === 'banned') {
    return [
      ...Object.keys(profile.value.banned?.dishes || {}).map((key) => ({
        icon: '🚫',
        title: displayDish(key, key),
        text: '被屏蔽的菜'
      })),
      ...Object.keys(profile.value.banned?.shops || {}).map((key) => ({
        icon: '🏪',
        title: profile.value.banned?.shopNames?.[key] || key,
        text: '被屏蔽的店'
      }))
    ]
  }
  if (section.value === 'history') {
    return (profile.value.history || []).map((item) => ({
      icon: '🍽',
      title: displayDish(item.dishId, item.name) || '一顿饭',
      text: [
        item.shopName || item.shop || '',
        item.ts ? new Date(item.ts).toLocaleString('zh-CN') : ''
      ].filter(Boolean).join(' · ')
    }))
  }
  if (section.value === 'rated') {
    const ratings = profile.value.ratings || {}
    return [
      ...Object.entries(ratings.dish || {}).map(([id, value]) => ({
        icon: '⭐',
        title: displayDish(id, id),
        text: `${typeof value === 'object' ? value.stars ?? value.rating : value} 星`
      })),
      ...Object.entries(ratings.shop || {}).map(([id, value]) => ({
        icon: '🏪',
        title: id,
        text: `${typeof value === 'object' ? value.stars ?? value.rating : value} 星`
      }))
    ]
  }
  return []
})

onMounted(async () => {
  try {
    await loadDishes()
  } catch (error) {
    notify(error.message, 'error')
  }
})
</script>

<template>
  <main class="page-shell memory-page">
    <header class="detail-header">
      <button type="button" class="back-button" @click="router.push('/me')">‹ 返回我的</button>
      <span class="eyebrow">AI 记忆</span>
    </header>

    <section class="panel-card">
      <div class="section-heading">
        <span class="step-number">记录</span>
        <div>
          <h2>{{ title }}</h2>
          <p>这些记录保存在后端账号中，Agent 推荐时会读取。</p>
        </div>
      </div>

      <div v-if="rows.length" class="memory-list">
        <article v-for="(row, index) in rows" :key="`${row.title}-${index}`" class="memory-row">
          <span class="memory-row-icon">{{ row.icon }}</span>
          <div>
            <strong>{{ row.title }}</strong>
            <p>{{ row.text }}</p>
          </div>
        </article>
      </div>
      <EmptyState
        v-else
        icon="🫙"
        title="这里还是空的"
        text="进行几次推荐、聊天或评分后，饭饭会在这里留下记录。"
      />
    </section>
  </main>
</template>
