<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { api } from '../api/client'
import LoadingState from '../components/LoadingState.vue'
import { catalogState, loadMeta } from '../stores/catalog'
import {
  authenticate,
  emptyProfile,
  logout,
  saveProfile,
  saveSettings,
  session,
  syncFromServer
} from '../stores/session'
import { notify } from '../stores/toast'

const route = useRoute()
const router = useRouter()
const authMode = ref('login')
const authForm = reactive({ username: '', password: '' })
const submitting = ref(false)
const saving = ref(false)
const submissions = ref([])
const submissionsLoading = ref(false)

const meta = computed(() => catalogState.meta)
const profile = computed(() => session.profile || emptyProfile())
const memoryItems = computed(() => [
  {
    section: 'taste',
    icon: '❤️',
    title: '喜欢与不喜欢',
    text: `${Object.keys(profile.value.likes || {}).length} 个喜欢 · ${Object.keys(profile.value.dislikes || {}).length} 个不喜欢`
  },
  {
    section: 'banned',
    icon: '🚫',
    title: '被屏蔽的推荐',
    text: `${Object.keys(profile.value.banned?.dishes || {}).length} 道菜 · ${Object.keys(profile.value.banned?.shops || {}).length} 家店`
  },
  {
    section: 'history',
    icon: '🧾',
    title: '最近吃过',
    text: `${profile.value.history?.length || 0} 条用餐记录`
  },
  {
    section: 'rated',
    icon: '⭐',
    title: '我的评价',
    text: `${Object.keys(profile.value.ratings?.dish || {}).length + Object.keys(profile.value.ratings?.shop || {}).length} 条评分`
  }
])

onMounted(async () => {
  await loadMeta().catch((error) => notify(error.message, 'error'))
  if (session.token) {
    await loadSubmissions()
  }
})

function toggleItem(list, value) {
  const index = list.indexOf(value)
  if (index === -1) {
    list.push(value)
  } else {
    list.splice(index, 1)
  }
}

async function submitAuth() {
  if (!authForm.username.trim() || !authForm.password) {
    notify('请输入账号和密码', 'error')
    return
  }
  submitting.value = true
  try {
    await authenticate(authMode.value, authForm.username.trim(), authForm.password)
    authForm.password = ''
    notify(authMode.value === 'login' ? '登录成功' : '注册成功', 'success')
    await loadSubmissions()
    const redirect = typeof route.query.redirect === 'string' ? route.query.redirect : '/'
    router.replace(redirect)
  } catch (error) {
    notify(error.message, 'error')
  } finally {
    submitting.value = false
  }
}

async function saveAllPreferences() {
  saving.value = true
  try {
    session.profile = {
      ...emptyProfile(),
      ...session.profile
    }
    await Promise.all([
      saveProfile(session.profile),
      saveSettings({
        city: session.profile.city,
        school: session.profile.school,
        defaultTier: session.profile.defaultTier
      })
    ])
    notify('口味与习惯已保存到后端账号', 'success')
  } catch (error) {
    notify(error.message, 'error')
  } finally {
    saving.value = false
  }
}

async function syncNow() {
  try {
    await syncFromServer()
    await loadSubmissions()
    notify('已从后端重新同步', 'success')
  } catch (error) {
    notify(error.message, 'error')
  }
}

async function loadSubmissions() {
  if (!session.token) {
    submissions.value = []
    return
  }
  submissionsLoading.value = true
  try {
    const response = await api.get('/submit/mine')
    submissions.value = response.items || []
  } catch (error) {
    notify(error.message, 'error')
  } finally {
    submissionsLoading.value = false
  }
}

function signOut() {
  logout()
  submissions.value = []
  notify('已退出登录', 'info')
}

function statusLabel(status) {
  return {
    pending: '待审核',
    accepted: '已收录',
    rejected: '未通过'
  }[status] || status
}
</script>

<template>
  <main class="page-shell me-page">
    <header class="me-head legacy-me-head">
      <div class="me-avatar">{{ session.user ? session.user.username.slice(0, 1) : '👤' }}</div>
      <div>
        <div class="mh-name">{{ session.user ? session.user.username : '干饭人' }}</div>
        <div class="mh-sub">
          {{ session.profile?.tastes?.length || session.profile?.allergies?.length ? '已经设置口味偏好' : '还没有设置口味偏好' }}
        </div>
      </div>
    </header>

    <LoadingState v-if="!meta" text="正在读取设置项…" />

    <template v-else>
      <section v-if="!session.user" class="panel-card auth-card">
        <div class="section-heading">
          <span class="step-number">账号</span>
          <div>
            <h2>{{ authMode === 'login' ? '登录饭饭' : '注册饭饭账号' }}</h2>
            <p>登录后才能使用 Agent 推荐、AI 聊天和跨设备同步。</p>
          </div>
        </div>
        <form class="auth-form" @submit.prevent="submitAuth">
          <label class="field-block">
            <span>用户名</span>
            <input v-model="authForm.username" type="text" autocomplete="username" />
          </label>
          <label class="field-block">
            <span>密码</span>
            <input v-model="authForm.password" type="password" autocomplete="current-password" />
          </label>
          <button type="submit" class="primary-action" :disabled="submitting">
            {{ submitting ? '请稍候…' : authMode === 'login' ? '登录' : '注册' }}
          </button>
        </form>
        <button
          type="button"
          class="text-button"
          @click="authMode = authMode === 'login' ? 'register' : 'login'"
        >
          {{ authMode === 'login' ? '还没有账号？去注册' : '已有账号？去登录' }}
        </button>
      </section>

      <section v-else class="panel-card account-card">
        <div>
          <span class="eyebrow">当前账号</span>
          <h2>{{ session.user.username }}</h2>
          <p>ID：{{ session.user.id }}</p>
        </div>
        <div class="account-actions">
          <button type="button" class="ghost-action" @click="syncNow">立即同步</button>
          <button type="button" class="text-button danger-text" @click="signOut">退出登录</button>
        </div>
      </section>

      <template v-if="session.user">
        <section class="panel-card">
          <div class="section-heading">
            <span class="step-number">口味</span>
            <div>
              <h2>忌口与偏好</h2>
              <p>忌口是硬过滤，偏好用于排序和推荐理由。</p>
            </div>
          </div>

          <div v-for="group in meta.allergyGroups" :key="group.title" class="setting-group">
            <h3>{{ group.title }}</h3>
            <div class="chip-wrap">
              <button
                v-for="item in group.items"
                :key="item"
                type="button"
                class="chip"
                :class="{ active: session.profile.allergies.includes(item) }"
                @click="toggleItem(session.profile.allergies, item)"
              >
                {{ item }}
              </button>
            </div>
          </div>

          <div class="setting-group">
            <h3>口味偏好</h3>
            <div class="chip-wrap">
              <button
                v-for="item in meta.tasteTags"
                :key="item"
                type="button"
                class="chip"
                :class="{ active: session.profile.tastes.includes(item) }"
                @click="toggleItem(session.profile.tastes, item)"
              >
                {{ item }}
              </button>
            </div>
          </div>

          <div class="setting-group">
            <h3>吃辣程度</h3>
            <div class="choice-row">
              <button
                v-for="level in meta.spiceLevels"
                :key="level.value"
                type="button"
                class="choice-pill"
                :class="{ active: session.profile.spiceMax === level.value }"
                @click="session.profile.spiceMax = level.value"
              >
                {{ level.label }}
              </button>
            </div>
          </div>
        </section>

        <section class="panel-card">
          <div class="section-heading">
            <span class="step-number">习惯</span>
            <div>
              <h2>默认地点与预算</h2>
              <p>这些选项会作为推荐页的初始值。</p>
            </div>
          </div>

          <div class="form-grid">
            <label>
              <span>城市</span>
              <select v-model="session.profile.city">
                <option v-for="city in meta.cities" :key="city.id" :value="city.id">
                  {{ city.name }}
                </option>
              </select>
            </label>
            <label>
              <span>学校</span>
              <select v-model="session.profile.school">
                <option v-for="school in meta.schools" :key="school.id" :value="school.id">
                  {{ school.name }}{{ school.hasCatalog ? '' : '（暂无档口）' }}
                </option>
              </select>
            </label>
          </div>

          <div class="setting-group">
            <h3>默认预算档位</h3>
            <div class="choice-row">
              <button
                v-for="tier in meta.tiers"
                :key="tier.id"
                type="button"
                class="choice-pill"
                :class="{ active: session.profile.defaultTier === tier.id }"
                @click="session.profile.defaultTier = tier.id"
              >
                {{ tier.emoji }} {{ tier.name }}
              </button>
            </div>
          </div>

          <button type="button" class="primary-action" :disabled="saving" @click="saveAllPreferences">
            {{ saving ? '正在保存…' : '保存到后端账号' }}
          </button>
        </section>

        <section class="memory-grid">
          <button
            v-for="item in memoryItems"
            :key="item.section"
            type="button"
            class="memory-card"
            @click="$router.push(`/memory/${item.section}`)"
          >
            <span class="memory-icon">{{ item.icon }}</span>
            <strong>{{ item.title }}</strong>
            <p>{{ item.text }}</p>
            <span>查看全部 ›</span>
          </button>
        </section>

        <section class="panel-card">
          <div class="section-heading">
            <span class="step-number">菜单</span>
            <div>
              <h2>我提交的菜单</h2>
              <p>审核状态直接来自后端。</p>
            </div>
          </div>
          <LoadingState v-if="submissionsLoading" text="正在读取提交记录…" />
          <div v-else-if="submissions.length" class="submission-list">
            <article v-for="item in submissions" :key="item.id" class="submission-row">
              <div>
                <strong>{{ item.shop_name }}</strong>
                <p>{{ new Date(item.created_at).toLocaleString('zh-CN') }}</p>
              </div>
              <span class="status-pill" :data-status="item.status">
                {{ statusLabel(item.status) }}
              </span>
            </article>
          </div>
          <p v-else class="soft-note">还没有提交记录。去“发现美食”上传菜单即可。</p>
        </section>
      </template>
    </template>
  </main>
</template>
