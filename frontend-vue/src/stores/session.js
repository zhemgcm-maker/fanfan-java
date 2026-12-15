import { reactive } from 'vue'
import { api } from '../api/client'

const TOKEN_KEY = 'fanfan_vue_token'
const USER_KEY = 'fanfan_vue_user'

function readStoredUser() {
  try {
    return JSON.parse(localStorage.getItem(USER_KEY) || 'null')
  } catch {
    return null
  }
}

export function emptyProfile() {
  return {
    allergies: [],
    tastes: [],
    spiceMax: 2,
    city: 'baoding',
    school: 'ncepu-bd',
    defaultTier: 'mid',
    savedAddresses: [],
    history: [],
    memory: [],
    likes: {},
    dislikes: {},
    banned: { dishes: {}, shops: {}, shopNames: {} },
    ratings: {
      dish: {},
      dishAt: {},
      shop: {},
      blockDish: {},
      blockDishAt: {},
      blockShop: {}
    }
  }
}

export const session = reactive({
  token: localStorage.getItem(TOKEN_KEY) || '',
  user: readStoredUser(),
  profile: null,
  settings: null,
  ready: false,
  loading: false
})

function applyAuth(payload) {
  session.token = payload.token
  session.user = payload.user
  localStorage.setItem(TOKEN_KEY, payload.token)
  localStorage.setItem(USER_KEY, JSON.stringify(payload.user))
}

export async function authenticate(mode, username, password) {
  session.loading = true
  try {
    const payload = await api.post(`/${mode}`, { username, password }, { timeout: 20000 })
    applyAuth(payload)
    await syncFromServer()
    return payload
  } finally {
    session.loading = false
  }
}

export async function restoreSession() {
  session.ready = false
  if (!session.token) {
    session.user = null
    session.ready = true
    return
  }
  try {
    session.user = await api.get('/me')
    localStorage.setItem(USER_KEY, JSON.stringify(session.user))
    await syncFromServer()
  } catch {
    logout()
  } finally {
    session.ready = true
  }
}

export async function syncFromServer() {
  if (!session.token) {
    return
  }
  const [profileResponse, settingsResponse] = await Promise.all([
    api.get('/profile').catch(() => ({ profile: null })),
    api.get('/settings').catch(() => ({ settings: null }))
  ])
  session.profile = {
    ...emptyProfile(),
    ...(profileResponse?.profile || {})
  }
  session.settings = settingsResponse?.settings || {}
}

export async function saveProfile(profile = session.profile) {
  if (!session.token) {
    throw new Error('登录后才能保存到账号')
  }
  session.profile = {
    ...emptyProfile(),
    ...profile
  }
  await api.put('/profile', { profile: session.profile })
}

export async function saveSettings(settings = session.settings) {
  if (!session.token) {
    throw new Error('登录后才能保存到账号')
  }
  session.settings = { ...(session.settings || {}), ...settings }
  await api.put('/settings', { settings: session.settings })
}

export function logout() {
  session.token = ''
  session.user = null
  session.profile = null
  session.settings = null
  localStorage.removeItem(TOKEN_KEY)
  localStorage.removeItem(USER_KEY)
}

window.addEventListener('fanfan:unauthorized', () => {
  session.token = ''
  session.user = null
  session.profile = null
})
