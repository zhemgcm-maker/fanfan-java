<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { RouterLink, useRouter } from 'vue-router'
import { api } from '../api/client'
import EmptyState from '../components/EmptyState.vue'
import LoadingState from '../components/LoadingState.vue'
import { catalogState, loadShops } from '../stores/catalog'
import { session } from '../stores/session'
import { notify } from '../stores/toast'

const router = useRouter()
const query = ref('')
const uploadOpen = ref(false)
const uploading = ref(false)
const files = ref([])
const uploadForm = reactive({
  shop: '',
  where: '',
  note: ''
})

const filteredShops = computed(() => {
  const q = query.value.trim().toLowerCase()
  if (!q) {
    return catalogState.shops
  }
  return catalogState.shops.filter((shop) => {
    const haystack = [
      shop.name,
      shop.campus,
      shop.canteen,
      shop.stall,
      shop.floor,
      shop.cuisine,
      ...(shop.menu || []).map((item) => item.name)
    ]
      .filter(Boolean)
      .join(' ')
      .toLowerCase()
    return haystack.includes(q)
  })
})

const groupedShops = computed(() => {
  const groups = new Map()
  for (const shop of filteredShops.value) {
    const groupName =
      shop.place === 'campus'
        ? [shop.campus, shop.canteen].filter(Boolean).join(' · ') || '校内食堂'
        : [shop.city, '校外/品牌菜单'].filter(Boolean).join(' · ')
    if (!groups.has(groupName)) {
      groups.set(groupName, [])
    }
    groups.get(groupName).push(shop)
  }
  return [...groups.entries()].sort((a, b) => a[0].localeCompare(b[0], 'zh-CN'))
})

onMounted(async () => {
  await loadShops().catch((error) => notify(error.message, 'error'))
})

function openUpload() {
  if (!session.token) {
    notify('登录后才能提交菜单', 'info')
    router.push({ name: 'me', query: { redirect: '/discover' } })
    return
  }
  uploadOpen.value = true
}

function closeUpload() {
  if (uploading.value) {
    return
  }
  uploadOpen.value = false
  files.value = []
  uploadForm.shop = ''
  uploadForm.where = ''
  uploadForm.note = ''
}

function handleFiles(event) {
  const selected = [...(event.target.files || [])]
  if (selected.length > 5) {
    notify('一次最多选择 5 张菜单照片', 'error')
  }
  files.value = selected.slice(0, 5)
}

function readImage(file) {
  return new Promise((resolve, reject) => {
    const image = new Image()
    const url = URL.createObjectURL(file)
    image.onload = () => {
      URL.revokeObjectURL(url)
      resolve(image)
    }
    image.onerror = () => {
      URL.revokeObjectURL(url)
      reject(new Error('图片读取失败'))
    }
    image.src = url
  })
}

async function compressImage(file) {
  const image = await readImage(file)
  const maxSide = 1600
  const ratio = Math.min(1, maxSide / Math.max(image.naturalWidth, image.naturalHeight))
  const width = Math.max(1, Math.round(image.naturalWidth * ratio))
  const height = Math.max(1, Math.round(image.naturalHeight * ratio))
  const canvas = document.createElement('canvas')
  canvas.width = width
  canvas.height = height
  const context = canvas.getContext('2d')
  context.drawImage(image, 0, 0, width, height)

  let quality = 0.82
  let blob = await new Promise((resolve) => canvas.toBlob(resolve, 'image/jpeg', quality))
  while (blob && blob.size > 220000 && quality > 0.5) {
    quality -= 0.08
    blob = await new Promise((resolve) => canvas.toBlob(resolve, 'image/jpeg', quality))
  }
  if (!blob) {
    throw new Error('图片压缩失败')
  }

  const data = await new Promise((resolve, reject) => {
    const reader = new FileReader()
    reader.onload = () => resolve(String(reader.result || '').split(',')[1] || '')
    reader.onerror = () => reject(new Error('图片编码失败'))
    reader.readAsDataURL(blob)
  })

  return {
    name: file.name.replace(/\.[^.]+$/, '') + '.jpg',
    type: 'image/jpeg',
    w: width,
    h: height,
    bytes: blob.size,
    data
  }
}

async function submitMenu() {
  if (!uploadForm.shop.trim()) {
    notify('请填写店名或档口名', 'error')
    return
  }
  if (!files.value.length) {
    notify('请选择至少一张菜单照片', 'error')
    return
  }
  uploading.value = true
  try {
    const images = []
    for (const file of files.value) {
      try {
        images.push(await compressImage(file))
      } catch {
        notify(`${file.name} 压缩失败，请换一张照片`, 'error')
        return
      }
    }
    const response = await api.post(
      '/submit',
      {
        id: globalThis.crypto?.randomUUID?.().replaceAll('-', '').slice(0, 20) ||
          `s${Date.now().toString(36)}`,
        shop: uploadForm.shop.trim(),
        where: uploadForm.where.trim(),
        note: uploadForm.note.trim(),
        images,
        at: Date.now(),
        client: 'fanfan-vue'
      },
      { timeout: 120000 }
    )
    notify(`提交成功，今天还可以提交 ${response.left} 家`, 'success')
    closeUpload()
  } catch (error) {
    notify(error.message, 'error')
  } finally {
    uploading.value = false
  }
}
</script>

<template>
  <main class="page-shell discover-page">
    <header class="me-head sticky-header legacy-find-head">
      <div class="find-head-top">
        <div class="me-avatar">🧾</div>
        <div class="find-head-title"><div class="mh-name">发现美食</div></div>
        <button type="button" class="upload-button" @click="openUpload">
          📷 拍照上传菜单
        </button>
      </div>
      <div class="mh-sub">
        {{ catalogState.shops.length }} 家商家已收录，菜单来自后端数据库。
      </div>
    </header>

    <div class="search-field">
      <span>🔍</span>
      <input
        v-model="query"
        type="search"
        placeholder="搜店名、食堂、档口或菜名"
      />
    </div>

    <LoadingState v-if="catalogState.loading" text="正在读取商家和菜单…" />

    <template v-else>
      <section
        v-for="[groupName, shops] in groupedShops"
        :key="groupName"
        class="shop-group"
      >
        <div class="shop-group-head">
          <h2>{{ groupName }}</h2>
          <span>{{ shops.length }} 家</span>
        </div>
        <div class="shop-grid">
          <RouterLink
            v-for="shop in shops"
            :key="shop.id"
            :to="{ name: 'shop-detail', params: { shopId: shop.id } }"
            class="shop-card"
          >
            <div class="shop-card-top">
              <div class="shop-avatar">🍽</div>
              <div>
                <h3>{{ shop.name }}</h3>
                <p>
                  {{ shop.canteen || shop.city }}
                  <template v-if="shop.floor"> · {{ shop.floor }}</template>
                </p>
              </div>
            </div>
            <div class="shop-card-meta">
              <span>{{ shop.cuisine || '综合' }}</span>
              <span>{{ shop.menu?.length || 0 }} 道菜</span>
              <span>人均 ¥{{ shop.avg || '—' }}</span>
            </div>
            <p class="shop-menu-preview">
              {{ (shop.menu || []).slice(0, 4).map((item) => item.name).join(' · ') || '菜单待补充' }}
            </p>
            <span class="shop-open">查看完整菜单 →</span>
          </RouterLink>
        </div>
      </section>

      <EmptyState
        v-if="!filteredShops.length"
        icon="🔍"
        title="没有搜到相关商家"
        text="换一个店名、食堂或菜名试试。"
      />
    </template>

    <div v-if="uploadOpen" class="modal-backdrop" @click.self="closeUpload">
      <section class="modal-card" role="dialog" aria-modal="true">
        <div class="modal-head">
          <div>
            <span class="eyebrow">菜单征集</span>
            <h2>上传一张菜单</h2>
          </div>
          <button type="button" class="icon-button" :disabled="uploading" @click="closeUpload">
            ✕
          </button>
        </div>

        <label class="field-block">
          <span>店名 / 档口名</span>
          <input v-model="uploadForm.shop" type="text" placeholder="例：第三食堂 · 麻辣香锅" />
        </label>
        <label class="field-block">
          <span>具体位置</span>
          <input v-model="uploadForm.where" type="text" placeholder="例：第三食堂二层" />
        </label>
        <label class="field-block">
          <span>备注</span>
          <input v-model="uploadForm.note" type="text" placeholder="价格日期、营业时间等" />
        </label>

        <label class="file-picker">
          <input
            type="file"
            accept="image/*"
            multiple
            :disabled="uploading"
            @change="handleFiles"
          />
          <span>📷 选择或拍摄菜单照片</span>
          <small>最多 5 张，上传前会压缩并去除 EXIF 定位信息</small>
        </label>
        <p v-if="files.length" class="selected-files">
          已选择：{{ files.map((file) => file.name).join('、') }}
        </p>

        <div class="modal-actions">
          <button type="button" class="ghost-action" :disabled="uploading" @click="closeUpload">
            取消
          </button>
          <button type="button" class="primary-action inline-action" :disabled="uploading" @click="submitMenu">
            {{ uploading ? '正在提交…' : '提交给开发者审核' }}
          </button>
        </div>
      </section>
    </div>
  </main>
</template>
