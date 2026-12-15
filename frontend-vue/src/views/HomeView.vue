<script setup>
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { api } from '../api/client'
import EmptyState from '../components/EmptyState.vue'
import LoadingState from '../components/LoadingState.vue'
import FanfanFace from '../components/FanfanFace.vue'
import { catalogState, loadMeta } from '../stores/catalog'
import { session } from '../stores/session'
import { notify } from '../stores/toast'

const router = useRouter()
const running = ref(false)
const result = ref(null)
const lastRequest = ref(null)
const openRank = ref(null)

const form = reactive({
  tier: '',
  budgetPerPerson: 45,
  people: 1,
  category: '',
  cravingTags: [],
  cravingText: '',
  place: 'campus',
  school: 'ncepu-bd',
  city: 'baoding',
  address: '华北电力大学（保定）',
  spiceMax: 2
})

const places = [
  { id: 'campus', icon: '🏫', label: '校内食堂（华电二校区）' },
  { id: 'takeout', icon: '🛵', label: '外卖送到' },
  { id: 'dinein', icon: '🚶', label: '到店堂食' }
]

const meta = computed(() => catalogState.meta)
const tiers = computed(() => meta.value?.tiers || [])
const peopleOptions = computed(() => meta.value?.people || [])
const categories = computed(() => meta.value?.categories || [])
const schools = computed(() => meta.value?.schools || [])
const cities = computed(() => meta.value?.cities || [])
const spiceLevels = computed(() => meta.value?.spiceLevels || [])
const cravingTags = computed(
  () => meta.value?.cravingTags?.[form.category] || []
)
const currentTier = computed(
  () => tiers.value.find((item) => item.id === form.tier) || null
)
const selectedSchool = computed(
  () => schools.value.find((item) => item.id === form.school) || null
)

const tableCap = computed(() => Math.round(form.budgetPerPerson * form.people))
const tableFloor = computed(() => Math.round(tableCap.value / 2))
const summaryMain = computed(() => {
  if (!form.tier) return '请先选择预算档位'
  if (!form.category) return `${currentTier.value?.name || ''} · ¥${form.budgetPerPerson}`
  const cat = categories.value.find((item) => item.id === form.category)
  return `${cat?.emoji || ''} ${cat?.name || ''} · ${form.people} 人`
})
const summarySub = computed(() => {
  if (!form.tier) return '1 / 3 步'
  if (!form.category) return '2 / 3 步'
  return `人均 ¥${form.budgetPerPerson}，整桌最多 ¥${tableCap.value}，建议不低于 ¥${tableFloor.value}`
})
const ranking = computed(() => result.value?.ranking || [])
const selectedRanking = computed(
  () => ranking.value.find((item) => item.selected) || null
)

watch(
  () => form.category,
  () => {
    form.cravingTags = []
  }
)

watch(
  () => form.place,
  (place) => {
    if (place === 'campus') {
      form.address = selectedSchool.value?.name || '华北电力大学（保定）'
    }
  }
)

watch(
  () => session.profile,
  (profile) => {
    if (!profile) {
      return
    }
    form.school = profile.school || form.school
    form.city = profile.city || form.city
    form.spiceMax = Number.isFinite(profile.spiceMax) ? profile.spiceMax : form.spiceMax
    form.tier = profile.defaultTier || form.tier
    const tier = tiers.value.find((item) => item.id === form.tier)
    if (tier) {
      form.budgetPerPerson = Math.min(tier.max, Math.max(tier.min, 45))
    }
  },
  { immediate: true }
)

onMounted(async () => {
  await loadMeta().catch((error) => notify(error.message, 'error'))
})

function chooseTier(tier) {
  form.tier = tier.id
  form.budgetPerPerson = Math.max(tier.min, Math.min(tier.max, 45))
}

function toggleCraving(tag) {
  const index = form.cravingTags.indexOf(tag)
  if (index === -1) {
    form.cravingTags.push(tag)
  } else {
    form.cravingTags.splice(index, 1)
  }
}

function buildPayload() {
  return {
    city: form.city,
    place: form.place,
    school: form.school,
    address: form.address.trim(),
    category: form.category,
    cravingText: form.cravingText.trim(),
    budgetPerPerson: Number(form.budgetPerPerson),
    people: Number(form.people),
    spiceMax: Number(form.spiceMax),
    cravingTags: [...form.cravingTags],
    avoidDishIds: [],
    avoidShopIds: []
  }
}

async function runRecommendation(reroll = false) {
  if (!form.tier) {
    notify('先选一个预算档位', 'error')
    return
  }
  if (!form.category) {
    notify('再选吃饭、吃面或其他', 'error')
    return
  }
  if (!session.token) {
    notify('登录后才能使用后端 Agent 配这一桌', 'info')
    router.push({ name: 'me', query: { redirect: '/' } })
    return
  }
  if (form.place !== 'campus' && !form.address.trim()) {
    notify('请先填写外卖或到店地址', 'error')
    return
  }
  const payload = lastRequest.value && reroll
    ? { ...lastRequest.value, avoidShopIds: [result.value?.restaurant?.id].filter(Boolean) }
    : buildPayload()

  running.value = true
  try {
    const response = await api.post('/agent/run', payload, { timeout: 120000 })
    lastRequest.value = payload
    if (!response.ok) {
      result.value = null
      openRank.value = null
      notify(response.error || '这次没有配出合适的一桌', 'error')
      return
    }
    result.value = response
    openRank.value = null
  } catch (error) {
    notify(error.message, 'error')
  } finally {
    running.value = false
  }
}

function toggleRank(rank) {
  openRank.value = openRank.value === rank ? null : rank
}

function chooseRanked(entry) {
  if (!result.value) return
  result.value = {
    ...result.value,
    restaurant: entry.restaurant,
    items: entry.items,
    total: entry.total,
    perPerson: entry.perPerson,
    reason: entry.reason,
    anchorDishId: entry.anchorDishId,
    ranking: ranking.value.map((item) => ({
      ...item,
      selected: item.rank === entry.rank
    }))
  }
  openRank.value = null
}

function rankMedal(rank) {
  return [null, '🥇', '🥈', '🥉'][rank] || `#${rank}`
}
</script>

<template>
  <main class="page-shell home-page" :class="{ 'has-result': result }">
    <header class="top-header legacy-home-header">
      <div class="brandline">
        <span class="logo"><FanfanFace /></span>
        <h1>饭饭AI 智能体</h1>
      </div>
      <p class="sub">
        先选预算档位，再选吃什么类型，剩下的交给 AI：从后端菜品库里过滤忌口、按口味配成一桌菜。
      </p>
      <div class="badges">
        <span class="badge">📍 {{ form.city === 'baoding' ? '保定' : form.city }}</span>
        <span class="badge">🌐 外卖送到 / 到店堂食</span>
        <span class="badge">🧠 后端 AI</span>
        <span class="badge">📚 {{ catalogState.dishCount || '—' }} 道菜</span>
      </div>
      <div class="me-card profile-shortcut" @click="router.push('/me')">
        <div class="me-row">
          <span class="r-icon">👤</span>
          <span class="r-label">
            我的口味档案
            <span class="me-hint">
              {{ session.user ? `已登录：${session.user.username}` : '还没有设置偏好' }}
            </span>
          </span>
          <span class="r-arrow">›</span>
        </div>
      </div>
    </header>

    <LoadingState v-if="!meta" text="正在读取后端目录…" />

    <template v-else>
      <section class="panel-card step-section">
        <div class="section-heading">
          <span class="step-number">1</span>
          <div>
            <h2>今天吃多大一口？</h2>
            <p>档位按人均算；几个人决定这一桌能花多少。</p>
          </div>
        </div>

        <div class="tier-grid">
          <button
            v-for="tier in tiers"
            :key="tier.id"
            type="button"
            class="tier-card"
            :class="{ active: form.tier === tier.id }"
            @click="chooseTier(tier)"
          >
            <span class="tier-emoji">{{ tier.emoji }}</span>
            <strong>{{ tier.name }}</strong>
            <small>¥{{ tier.min }}–{{ tier.max }}</small>
            <span>{{ tier.desc }}</span>
          </button>
        </div>

        <div class="budget-line">
          <label for="budget">人均预算</label>
          <strong>¥{{ form.budgetPerPerson }}</strong>
        </div>
        <input
          id="budget"
          v-model.number="form.budgetPerPerson"
          class="range-input"
          type="range"
          :min="currentTier?.min || 10"
          :max="currentTier?.max || 200"
          step="1"
        />
        <p class="soft-note">
          {{ form.people }} 人整桌预算上限 ¥{{ tableCap }}，建议不低于 ¥{{ tableFloor }}。
        </p>

        <div class="choice-row">
          <button
            v-for="person in peopleOptions"
            :key="person.n"
            type="button"
            class="choice-pill"
            :class="{ active: form.people === person.n }"
            @click="form.people = person.n"
          >
            {{ person.label }}
          </button>
        </div>
      </section>

      <section v-if="form.tier" class="panel-card step-section">
        <div class="section-heading">
          <span class="step-number">2</span>
          <div>
            <h2>想吃哪一类？</h2>
            <p>配米饭吃选「吃饭」，配面/粉吃选「吃面」，整份菜和小吃选「其他」。</p>
          </div>
        </div>

        <div class="category-grid">
          <button
            v-for="category in categories"
            :key="category.id"
            type="button"
            class="category-card"
            :class="{ active: form.category === category.id }"
            @click="form.category = category.id"
          >
            <span>{{ category.emoji }}</span>
            <strong>{{ category.name }}</strong>
            <small>{{ category.sub }}</small>
          </button>
        </div>

        <div class="chip-wrap">
          <button
            v-for="tag in cravingTags"
            :key="tag"
            type="button"
            class="chip"
            :class="{ active: form.cravingTags.includes(tag) }"
            @click="toggleCraving(tag)"
          >
            {{ tag }}
          </button>
        </div>

        <textarea
          v-model="form.cravingText"
          class="text-area"
          rows="3"
          placeholder="例：想吃得热乎一点，两个人，不要太辣"
        />
      </section>

      <section v-if="form.tier && form.category" class="panel-card step-section">
        <div class="section-heading">
          <span class="step-number">3</span>
          <div>
            <h2>今天想吃什么感觉？</h2>
            <p>选口味标签和地点；食堂只读取已录入学校，不会拿别的学校档口顶替。</p>
          </div>
        </div>

        <div class="legacy-field">
          <span>在哪儿吃？</span>
          <select v-model="form.place">
            <option v-for="place in places" :key="place.id" :value="place.id">
              {{ place.icon }} {{ place.label }}
            </option>
          </select>
        </div>

        <div class="form-grid">
          <label>
            <span>城市</span>
            <select v-model="form.city">
              <option v-for="city in cities" :key="city.id" :value="city.id">
                {{ city.name }}
              </option>
            </select>
          </label>
          <label>
            <span>辣度</span>
            <select v-model.number="form.spiceMax">
              <option
                v-for="level in spiceLevels"
                :key="level.value"
                :value="level.value"
              >
                {{ level.label }}
              </option>
            </select>
          </label>
        </div>

        <label v-if="form.place === 'campus'" class="field-block">
          <span>学校</span>
          <select v-model="form.school">
            <option
              v-for="school in schools"
              :key="school.id"
              :value="school.id"
            >
              {{ school.name }}{{ school.hasCatalog ? '' : '（暂无档口）' }}
            </option>
          </select>
        </label>
        <p
          v-if="form.place === 'campus' && selectedSchool && !selectedSchool.hasCatalog"
          class="warning-note"
        >
          这所学校还没有录入档口。饭饭会如实返回搜不到，不会借用其他学校的数据。
        </p>

        <label v-if="form.place !== 'campus'" class="field-block">
          <span>{{ form.place === 'takeout' ? '送达地址' : '到店位置' }}</span>
          <input
            v-model="form.address"
            type="text"
            placeholder="例：华北电力大学二校区南门"
          />
        </label>
      </section>

      <div v-if="!result" class="home-action-bar">
        <div class="home-action-inner">
          <div class="summary">
            <b>{{ summaryMain }}</b>
            <span>{{ summarySub }}</span>
          </div>
          <button
            type="button"
            class="primary-action action-button"
            :disabled="running || !form.tier || !form.category"
            @click="runRecommendation(false)"
          >
            {{ running ? '正在配这一桌…' : '开始推荐' }}
          </button>
        </div>
      </div>

      <LoadingState v-if="running" text="后端 Agent 正在检索菜品和店铺…" />

      <section v-if="result" class="result-card">
        <div class="result-head">
          <div>
            <span class="eyebrow">
              {{ result.source === 'agent' ? 'AI Agent 配桌' : '后端算法配桌' }}
            </span>
            <h2>{{ result.restaurant?.name || '推荐结果' }}</h2>
            <p>
              {{ result.restaurant?.canteen || result.restaurant?.cuisine || '真实店铺' }}
              <template v-if="result.restaurant?.stall">
                · {{ result.restaurant.stall }}
              </template>
            </p>
          </div>
          <div class="total-badge">
            <strong>¥{{ result.total }}</strong>
            <span>人均 ¥{{ result.perPerson }}</span>
          </div>
        </div>

        <div v-if="selectedRanking" class="selected-score">
          <span>综合评分</span>
          <strong>{{ Math.round(selectedRanking.score) }}</strong>
          <small>第 {{ selectedRanking.rank }} 名</small>
        </div>

        <div class="dish-list">
          <article v-for="item in result.items" :key="item.dishId" class="dish-row">
            <div class="dish-main">
              <span class="role-dot" :data-role="item.role" />
              <div>
                <strong>{{ item.name }}</strong>
                <p>{{ item.desc || '来自这家店的已录入菜单' }}</p>
              </div>
            </div>
            <div class="dish-price">
              ¥{{ item.price }}<small v-if="item.qty > 1"> × {{ item.qty }}</small>
            </div>
          </article>
        </div>

        <p class="result-reason">{{ result.reason || '按预算、口味和真实菜单配好这一桌。' }}</p>

        <details v-if="result.trace?.length" class="trace-box">
          <summary>查看后端决策过程</summary>
          <ol>
            <li v-for="step in result.trace" :key="`${step.step}-${step.tool}`">
              <strong>{{ step.tool }}</strong>
              <span>{{ step.summary }}</span>
            </li>
          </ol>
        </details>

        <div class="result-actions">
          <button type="button" class="ghost-action" @click="runRecommendation(true)">
            换一家
          </button>
          <button type="button" class="soft-action" @click="result = null">
            重新选择
          </button>
        </div>
      </section>

      <section v-if="ranking.length" class="ranking-panel">
        <div class="ranking-title">
          <div>
            <span class="eyebrow">评分排行榜</span>
            <h2>这一档配出的 {{ ranking.length }} 桌</h2>
          </div>
          <span class="ranking-tip">点开看评分明细</span>
        </div>

        <div class="ranking-list">
          <article
            v-for="entry in ranking"
            :key="`${entry.rank}-${entry.restaurant?.id}`"
            class="ranking-card"
            :class="{ selected: entry.selected, open: openRank === entry.rank }"
          >
            <button
              type="button"
              class="ranking-head"
              :aria-expanded="openRank === entry.rank"
              @click="toggleRank(entry.rank)"
            >
              <span class="ranking-medal">{{ rankMedal(entry.rank) }}</span>
              <span class="ranking-main">
                <strong>{{ entry.restaurant?.name }}</strong>
                <small>
                  {{ (entry.items || []).map((item) => item.name).join(' ＋ ') }}
                </small>
              </span>
              <span class="ranking-score">
                <b>{{ Math.round(entry.score) }}</b>
                <small>分 · 人均 ¥{{ entry.perPerson }}</small>
              </span>
              <span class="ranking-caret">{{ openRank === entry.rank ? '⌃' : '›' }}</span>
            </button>

            <div v-if="openRank === entry.rank" class="ranking-detail">
              <div class="ranking-breakdown">
                <div
                  v-for="part in entry.breakdown"
                  :key="part.label"
                  class="ranking-bar-row"
                >
                  <span>{{ part.label }}</span>
                  <span class="ranking-track">
                    <span
                      class="ranking-fill"
                      :style="{ width: `${Math.max(4, Math.round(part.score / part.max * 100))}%` }"
                    />
                  </span>
                  <b>{{ Math.round(part.score) }}/{{ part.max }}</b>
                </div>
              </div>

              <div class="ranking-items">
                <div
                  v-for="item in entry.items"
                  :key="`${entry.rank}-${item.dishId}`"
                  class="ranking-item-row"
                >
                  <span>
                    <b>{{ item.name }}</b>
                    <small v-if="item.qty > 1"> × {{ item.qty }}</small>
                  </span>
                  <span>¥{{ item.price }}</span>
                </div>
              </div>

              <div class="ranking-summary">
                <span>合计 <b>¥{{ entry.total }}</b></span>
                <span>人均 ¥{{ entry.perPerson }}</span>
              </div>
              <p class="ranking-reason">{{ entry.reason }}</p>
              <button
                type="button"
                class="ranking-pick"
                :disabled="entry.selected"
                @click="chooseRanked(entry)"
              >
                {{ entry.selected ? '当前正在看这一桌' : '就选这一桌' }}
              </button>
            </div>
          </article>
        </div>
      </section>

      <EmptyState
        v-if="catalogState.error && !catalogState.loading"
        icon="🛠"
        title="后端目录还没连上"
        :text="catalogState.error"
      >
        <button type="button" class="ghost-action" @click="$router.go(0)">
          重新加载
        </button>
      </EmptyState>
    </template>
  </main>
</template>
