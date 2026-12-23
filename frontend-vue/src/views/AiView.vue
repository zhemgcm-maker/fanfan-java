<script setup>
import { computed, nextTick, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { api } from '../api/client'
import EmptyState from '../components/EmptyState.vue'
import FanfanFace from '../components/FanfanFace.vue'
import { catalogState, loadDishOfDay } from '../stores/catalog'
import { session } from '../stores/session'
import { notify } from '../stores/toast'

const router = useRouter()
const input = ref('')
const sending = ref(false)
const recommending = ref(false)
const recommendation = ref(null)
const messageList = ref(null)
const messages = ref([
  {
    role: 'assistant',
    content: '想聊饮食文化，或者直接让我按聊天配一桌都可以。'
  }
])

const lastUserMessage = computed(
  () => [...messages.value].reverse().find((item) => item.role === 'user')?.content || ''
)

onMounted(async () => {
  try {
    await loadDishOfDay()
  } catch (error) {
    notify(error.message, 'error')
  }
})

async function scrollToBottom() {
  await nextTick()
  if (messageList.value) {
    messageList.value.scrollTop = messageList.value.scrollHeight
  }
}

function requireLogin() {
  if (session.token) {
    return true
  }
  notify('这个功能需要登录后使用', 'info')
  router.push({ name: 'me', query: { redirect: '/ai' } })
  return false
}

async function sendMessage() {
  const text = input.value.trim()
  if (!text || sending.value || !requireLogin()) {
    return
  }
  messages.value.push({ role: 'user', content: text })
  input.value = ''
  sending.value = true
  await scrollToBottom()

  try {
    const response = await api.post(
      '/ai/chat',
      {
        messages: messages.value
          .filter((item) => item.role === 'user' || item.role === 'assistant')
          .slice(-12)
          .map((item) => ({ role: item.role, content: item.content }))
      },
      { timeout: 120000 }
    )
    messages.value.push({
      role: 'assistant',
      content: response.text || '这次没有收到有效回复。',
      meta: response.model ? `${response.model} · ${Math.round((response.ms || 0) / 100) / 10}s` : ''
    })
  } catch (error) {
    messages.value.push({
      role: 'assistant',
      content: `连接后端失败：${error.message}`,
      error: true
    })
  } finally {
    sending.value = false
    await scrollToBottom()
  }
}

function newChat() {
  messages.value = [
    {
      role: 'assistant',
      content: '新对话开始。你可以继续问饮食文化，或者点“根据聊天推荐菜”。'
    }
  ]
  recommendation.value = null
}

async function recommendFromChat() {
  if (!requireLogin()) {
    return
  }
  const cravingText = lastUserMessage.value
  if (!cravingText) {
    notify('先聊一句想吃什么，再让我配菜', 'info')
    return
  }

  recommending.value = true
  try {
    const profile = session.profile || {}
    const payload = {
      city: profile.city || 'baoding',
      place: 'campus',
      school: profile.school || 'ncepu-bd',
      address: '',
      category: 'rice',
      cravingText,
      budgetPerPerson: profile.defaultTier === 'good' ? 100 : profile.defaultTier === 'small' ? 20 : 45,
      people: 1,
      spiceMax: Number.isFinite(profile.spiceMax) ? profile.spiceMax : 2,
      cravingTags: [],
      avoidDishIds: [],
      avoidShopIds: []
    }
    const response = await api.post('/agent/run', payload, { timeout: 120000 })
    if (!response.ok) {
      notify(response.error || '这次没有配出合适的一桌', 'error')
      return
    }
    recommendation.value = response
  } catch (error) {
    notify(error.message, 'error')
  } finally {
    recommending.value = false
  }
}
</script>

<template>
  <main class="page-shell ai-page">
    <header class="top-header legacy-ai-header">
      <div class="brandline">
        <span class="logo ai-logo"><FanfanFace /></span>
        <h1>饭饭AI</h1>
      </div>
      <p class="sub">
        陪你聊各地的吃：这道菜什么来头、哪个菜系什么脾气、两个人多少钱够。想让我直接出方案，就点下方的推荐按钮。
      </p>
    </header>

    <section v-if="catalogState.dishOfDay" class="daily-card">
      <div class="daily-head">
        <span class="eyebrow">今日一菜</span>
        <span>{{ catalogState.dishOfDay.cui }}</span>
      </div>
      <h2>{{ catalogState.dishOfDay.name }}</h2>
      <p>{{ catalogState.dishOfDay.desc || '来自后端的今日菜品。' }}</p>
      <div class="daily-foot">
        <span>参考价 ¥{{ catalogState.dishOfDay.price }}</span>
        <span>{{ catalogState.dishOfDay.tags?.slice(0, 3).join(' · ') }}</span>
      </div>
    </section>

    <section class="chat-panel">
      <div class="chat-toolbar">
        <div>
          <strong>和饭饭聊聊</strong>
          <span v-if="session.user">已登录：{{ session.user.username }}</span>
          <span v-else>登录后开始聊天</span>
        </div>
        <button type="button" class="text-button" @click="newChat">新对话</button>
      </div>

      <div ref="messageList" class="message-list">
        <article
          v-for="(message, index) in messages"
          :key="index"
          class="message-row"
          :class="message.role"
        >
          <div class="message-avatar">
            <span v-if="message.role === 'user'">我</span>
            <FanfanFace v-else />
          </div>
          <div class="message-bubble" :class="{ error: message.error }">
            <p>{{ message.content }}</p>
            <small v-if="message.meta">{{ message.meta }}</small>
          </div>
        </article>
        <article v-if="sending" class="message-row assistant">
          <div class="message-avatar"><FanfanFace /></div>
          <div class="message-bubble typing"><span /><span /><span /></div>
        </article>
      </div>

      <div class="chat-actions">
        <button
          type="button"
          class="ghost-action"
          :disabled="recommending || !lastUserMessage"
          @click="recommendFromChat"
        >
          {{ recommending ? '正在配桌…' : '🍽 根据聊天推荐菜' }}
        </button>
      </div>

      <form class="composer" @submit.prevent="sendMessage">
        <textarea
          v-model="input"
          rows="1"
          placeholder="比如：江西菜为什么这么辣？"
          @keydown.enter.exact.prevent="sendMessage"
        />
        <button type="submit" :disabled="sending || !input.trim()">
          发送
        </button>
      </form>
    </section>

    <section v-if="recommendation" class="result-card compact-result">
      <div class="result-head">
        <div>
          <span class="eyebrow">
            {{ recommendation.source === 'agent' ? 'Agent 推荐' : '后端算法推荐' }}
          </span>
          <h2>{{ recommendation.restaurant?.name }}</h2>
        </div>
        <div class="total-badge">
          <strong>¥{{ recommendation.total }}</strong>
          <span>人均 ¥{{ recommendation.perPerson }}</span>
        </div>
      </div>
      <div class="dish-list">
        <article
          v-for="item in recommendation.items"
          :key="item.dishId"
          class="dish-row"
        >
          <div class="dish-main">
            <span class="role-dot" :data-role="item.role" />
            <div>
              <strong>{{ item.name }}</strong>
              <p>
                {{
                  item.desc ||
                  (recommendation.menuEvidence === 'uncollected'
                    ? '菜单未采集，为 AI 根据店铺类型推测的菜品'
                    : '来自这家店的真实菜单')
                }}
              </p>
            </div>
          </div>
          <div class="dish-price">
            ¥{{ item.price }}<small v-if="item.priceEstimated"> · 估算</small>
          </div>
        </article>
      </div>
      <p class="result-reason">{{ recommendation.reason }}</p>
      <p
        v-if="
          recommendation.menuEvidence === 'uncollected' ||
          recommendation.availabilityConfidence === 'estimated'
        "
        class="estimated-note"
      >
        <strong>菜单未采集</strong>
        {{
          recommendation.caveat ||
          '菜品供应与价格为 AI 推测，到店前请向商家确认。'
        }}
      </p>
    </section>

    <EmptyState
      v-if="!session.token"
      icon="🔐"
      title="登录后解锁 AI 聊天和 Agent 配桌"
      text="账号、口味画像和聊天上下文都由后端管理。"
    >
      <button
        type="button"
        class="primary-action inline-action"
        @click="$router.push({ name: 'me', query: { redirect: '/ai' } })"
      >
        去登录
      </button>
    </EmptyState>
  </main>
</template>
