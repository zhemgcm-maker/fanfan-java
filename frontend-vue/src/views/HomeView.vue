<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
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
const locationSuggestions = ref([])
const locationLoading = ref(false)
const locationOpen = ref(false)
const locationError = ref('')
const cityLandmarks = ref([])
const landmarkLoading = ref(false)
const landmarkError = ref('')
const selectedLandmarkId = ref('')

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
  originLng: null,
  originLat: null,
  originFormattedAddress: '',
  targetShopId: '',
  spiceMax: 2
})

let locationSearchTimer = null
let locationRequestSerial = 0
let landmarkRequestSerial = 0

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
const currentCityName = computed(
  () =>
    cities.value.find((city) => city.id === form.city)?.name ||
    (form.city === 'baoding' ? '保定' : form.city)
)
const cravingTags = computed(
  () => meta.value?.cravingTags?.[form.category] || []
)
const currentTier = computed(
  () => tiers.value.find((item) => item.id === form.tier) || null
)
const selectedSchool = computed(
  () => schools.value.find((item) => item.id === form.school) || null
)
const hasSelectedLocation = computed(
  () =>
    Number.isFinite(form.originLng) &&
    Number.isFinite(form.originLat)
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
  (place, previousPlace) => {
    if (place === 'campus') {
      form.address = selectedSchool.value?.name || '华北电力大学（保定）'
      clearLocationSelection()
    } else if (previousPlace === 'campus') {
      clearLocationSelection(true)
    }
  }
)

watch(selectedSchool, (school) => {
  if (form.place === 'campus' && school) {
    form.address = school.name
  }
})

watch(
  () => form.city,
  (city) => {
    if (form.place === 'campus') {
      loadCityLandmarks(city)
      return
    }
    const currentQuery = form.address
    clearLocationSelection()
    if (currentQuery.trim()) {
      form.address = currentQuery
      scheduleLocationSearch(currentQuery)
    }
    loadCityLandmarks(city)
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
  loadCityLandmarks(form.city)
  await loadMeta().catch((error) => notify(error.message, 'error'))
})

onBeforeUnmount(() => {
  locationRequestSerial += 1
  landmarkRequestSerial += 1
  if (locationSearchTimer) {
    window.clearTimeout(locationSearchTimer)
  }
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
    originLng: form.originLng,
    originLat: form.originLat,
    originFormattedAddress: form.originFormattedAddress.trim(),
    targetShopId: form.targetShopId,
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

function clearLocationSelection(clearAddress = false) {
  form.originLng = null
  form.originLat = null
  form.originFormattedAddress = ''
  form.targetShopId = ''
  selectedLandmarkId.value = ''
  locationSuggestions.value = []
  locationError.value = ''
  locationLoading.value = false
  locationOpen.value = false
  locationRequestSerial += 1
  if (locationSearchTimer) {
    window.clearTimeout(locationSearchTimer)
    locationSearchTimer = null
  }
  if (clearAddress) {
    form.address = ''
  }
}

function onLocationInput(event) {
  form.address = event.target.value
  form.originLng = null
  form.originLat = null
  form.originFormattedAddress = ''
  form.targetShopId = ''
  selectedLandmarkId.value = ''
  locationSuggestions.value = []
  locationError.value = ''
  locationOpen.value = true
  scheduleLocationSearch(form.address)
}

function onLocationFocus() {
  if (locationSuggestions.value.length) {
    locationOpen.value = true
  } else if (form.address.trim().length >= 2) {
    scheduleLocationSearch(form.address)
  }
}

function onLocationBlur() {
  window.setTimeout(() => {
    locationOpen.value = false
  }, 120)
}

function scheduleLocationSearch(value) {
  if (locationSearchTimer) {
    window.clearTimeout(locationSearchTimer)
  }
  locationRequestSerial += 1
  const serial = locationRequestSerial
  const query = value.trim()
  locationLoading.value = false
  locationSuggestions.value = []

  if (Array.from(query).length < 2) {
    locationError.value = query
      ? '请再输入至少 1 个字，饭饭才能匹配真实地点'
      : ''
    return
  }
  if (!session.token) {
    locationError.value = '登录后才能搜索并定位真实地址'
    return
  }

  locationSearchTimer = window.setTimeout(() => {
    searchLocations(query, serial)
  }, 350)
}

async function searchLocations(query, serial) {
  locationLoading.value = true
  locationError.value = ''
  try {
    const payload = await api.get(
      `/location/suggestions?query=${encodeURIComponent(query)}&city=${encodeURIComponent(form.city)}`,
      { timeout: 12000 }
    )
    if (serial !== locationRequestSerial) {
      return
    }
    locationSuggestions.value = payload?.suggestions || []
    locationOpen.value = true
    if (!locationSuggestions.value.length) {
      locationError.value = '没有匹配到可定位的地址，请换一个更完整的名称'
    }
  } catch (error) {
    if (serial !== locationRequestSerial) {
      return
    }
    locationSuggestions.value = []
    locationError.value = error.message || '地址匹配失败，请稍后再试'
  } finally {
    if (serial === locationRequestSerial) {
      locationLoading.value = false
    }
  }
}

function chooseLocation(suggestion) {
  form.address = suggestion.name
  form.originLng = Number(suggestion.lng)
  form.originLat = Number(suggestion.lat)
  form.originFormattedAddress =
    suggestion.fullAddress || suggestion.name
  form.targetShopId = suggestion.localShopId || ''
  selectedLandmarkId.value = ''
  locationSuggestions.value = []
  locationError.value = ''
  locationOpen.value = false
  locationRequestSerial += 1
}

async function loadCityLandmarks(city) {
  landmarkRequestSerial += 1
  const serial = landmarkRequestSerial
  const cityCode = city || 'baoding'
  landmarkLoading.value = true
  landmarkError.value = ''
  try {
    const payload = await api.get(
      `/location/landmarks?city=${encodeURIComponent(cityCode)}`
    )
    if (serial !== landmarkRequestSerial) {
      return
    }
    cityLandmarks.value = payload?.landmarks || []
  } catch (error) {
    if (serial !== landmarkRequestSerial) {
      return
    }
    cityLandmarks.value = []
    landmarkError.value = error.message || '热门地标暂时没有加载出来'
  } finally {
    if (serial === landmarkRequestSerial) {
      landmarkLoading.value = false
    }
  }
}

async function chooseLandmark(landmark) {
  form.address = landmark.name
  form.originLng = Number(landmark.lng)
  form.originLat = Number(landmark.lat)
  form.originFormattedAddress = landmark.address
    ? `${landmark.address} · ${landmark.name}`
    : landmark.name
  form.targetShopId = ''
  selectedLandmarkId.value = landmark.id
  locationSuggestions.value = []
  locationError.value = ''
  locationOpen.value = false
  locationRequestSerial += 1
  await runRecommendation(false)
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
  if (
    form.place !== 'campus' &&
    (!form.address.trim() || !hasSelectedLocation.value)
  ) {
    notify('请先输入地址，并从匹配结果中选择一个真实地点', 'error')
    return
  }
  let payload = buildPayload()
  if (lastRequest.value && reroll) {
    const avoidShopIds = new Set(lastRequest.value.avoidShopIds || [])
    const avoidDishIds = new Set(lastRequest.value.avoidDishIds || [])
    if (result.value?.restaurant?.id) {
      avoidShopIds.add(result.value.restaurant.id)
    }
    for (const item of result.value?.items || []) {
      if (item.dishId) {
        avoidDishIds.add(item.dishId)
      }
    }
    payload = {
      ...lastRequest.value,
      avoidShopIds: [...avoidShopIds].slice(-12),
      avoidDishIds: [...avoidDishIds].slice(-18)
    }
  }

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
    menuEvidence: entry.menuEvidence ?? result.value.menuEvidence,
    availabilityConfidence:
      entry.availabilityConfidence ?? result.value.availabilityConfidence,
    caveat: entry.caveat ?? result.value.caveat,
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
        <span class="badge">📍 {{ currentCityName }}</span>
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

        <div v-if="form.place !== 'campus'" class="field-block location-picker">
          <label for="destination-location" class="location-label">
            {{ form.place === 'takeout' ? '送达地址' : '到店位置' }}
          </label>
          <input
            id="destination-location"
            :value="form.address"
            type="search"
            autocomplete="off"
            placeholder="输入地址或地点，例如：华电二校区南门"
            @input="onLocationInput"
            @focus="onLocationFocus"
            @blur="onLocationBlur"
          />
          <p v-if="locationLoading" class="location-hint loading">
            正在匹配高德真实地点…
          </p>
          <p v-else-if="locationError" class="location-hint error">
            {{ locationError }}
          </p>
          <p v-else-if="hasSelectedLocation" class="location-hint selected">
            📍 已定位：{{ form.originFormattedAddress || form.address }}
            <span>{{ form.originLng.toFixed(6) }}, {{ form.originLat.toFixed(6) }}</span>
          </p>
          <p v-else class="location-hint">
            输入至少 2 个字，会自动匹配几个真实地点供你选择。
          </p>

          <div
            v-if="locationOpen && locationSuggestions.length"
            class="location-suggestions"
            role="listbox"
            aria-label="地址候选项"
          >
            <button
              v-for="suggestion in locationSuggestions"
              :key="`${suggestion.id}-${suggestion.location}`"
              type="button"
              class="location-suggestion"
              role="option"
              @mousedown.prevent="chooseLocation(suggestion)"
            >
              <span class="location-pin">📍</span>
              <span class="location-copy">
                <strong>{{ suggestion.name }}</strong>
                <small>
                  {{ suggestion.fullAddress || suggestion.location }}
                  <template v-if="suggestion.menuCollected"> · 已采集真实菜单</template>
                </small>
              </span>
              <span class="location-coordinate">
                {{ Number(suggestion.lng).toFixed(4) }},
                {{ Number(suggestion.lat).toFixed(4) }}
              </span>
            </button>
          </div>
        </div>

        <section
          v-if="form.place !== 'campus'"
          class="landmark-section"
          aria-labelledby="landmark-title"
        >
          <div class="landmark-heading">
            <strong id="landmark-title">
              {{ currentCityName }}热门地标
            </strong>
            <span>点击后直接推荐周边店铺</span>
          </div>
          <p v-if="landmarkLoading" class="landmark-state">
            正在读取城市地标…
          </p>
          <p v-else-if="landmarkError" class="landmark-state error">
            {{ landmarkError }}
          </p>
          <div v-else class="landmark-grid">
            <button
              v-for="landmark in cityLandmarks"
              :key="landmark.id"
              type="button"
              class="landmark-button"
              :class="{ active: selectedLandmarkId === landmark.id }"
              :disabled="running"
              @click="chooseLandmark(landmark)"
            >
              <span>📍</span>
              <strong>{{ landmark.name }}</strong>
              <small>{{ landmark.address }}</small>
            </button>
          </div>
        </section>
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
                <p>
                  {{
                    item.desc ||
                    (result.menuEvidence === 'uncollected'
                      ? '菜单未采集，为 AI 根据店铺类型推测的菜品'
                      : '来自这家店的已录入菜单')
                  }}
                </p>
              </div>
            </div>
            <div class="dish-price">
              ¥{{ item.price }}
              <small v-if="item.qty > 1"> × {{ item.qty }}</small>
              <small v-if="item.priceEstimated"> · 估算</small>
            </div>
          </article>
        </div>

        <p class="result-reason">{{ result.reason || '按预算、口味和真实菜单配好这一桌。' }}</p>
        <p
          v-if="
            result.menuEvidence === 'uncollected' ||
            result.availabilityConfidence === 'estimated'
          "
          class="estimated-note"
        >
          <strong>菜单未采集</strong>
          {{ result.caveat || '菜品供应与价格为 AI 推测，到店前请向商家确认。' }}
        </p>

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
