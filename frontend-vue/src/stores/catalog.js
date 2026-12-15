import { computed, reactive } from 'vue'
import { api } from '../api/client'

export const catalogState = reactive({
  meta: null,
  shops: [],
  dishes: [],
  dishOfDay: null,
  dishCount: 0,
  menuCount: 0,
  loading: false,
  error: '',
  _metaPromise: null,
  _shopPromise: null,
  _dishPromise: null
})

export const shopById = computed(() => {
  return new Map(catalogState.shops.map((shop) => [String(shop.id), shop]))
})

export const dishById = computed(() => {
  return new Map(catalogState.dishes.map((dish) => [String(dish.id), dish]))
})

export async function loadMeta() {
  if (catalogState.meta) {
    return catalogState.meta
  }
  if (!catalogState._metaPromise) {
    catalogState._metaPromise = api.get('/catalog/meta')
      .then((meta) => {
        catalogState.meta = meta
        return meta
      })
      .finally(() => {
        catalogState._metaPromise = null
      })
  }
  return catalogState._metaPromise
}

export async function loadShops(force = false) {
  if (catalogState.shops.length && !force) {
    return catalogState.shops
  }
  if (!catalogState._shopPromise) {
    catalogState.loading = true
    catalogState.error = ''
    catalogState._shopPromise = Promise.all([
      catalogState.meta || loadMeta(),
      api.get('/catalog')
    ])
      .then(([, payload]) => {
        catalogState.shops = payload.shops || []
        catalogState.dishCount = payload.dishCount || 0
        catalogState.menuCount = payload.menuCount || 0
        return catalogState.shops
      })
      .catch((error) => {
        catalogState.error = error.message
        throw error
      })
      .finally(() => {
        catalogState.loading = false
        catalogState._shopPromise = null
      })
  }
  return catalogState._shopPromise
}

export async function loadDishes(force = false) {
  if (catalogState.dishes.length && !force) {
    return catalogState.dishes
  }
  if (!catalogState._dishPromise) {
    catalogState._dishPromise = api.get('/catalog/dishes')
      .then((payload) => {
        catalogState.dishes = payload.dishes || []
        return catalogState.dishes
      })
      .finally(() => {
        catalogState._dishPromise = null
      })
  }
  return catalogState._dishPromise
}

export async function loadDishOfDay() {
  const payload = await api.get('/catalog/dish-of-day')
  catalogState.dishOfDay = payload.dish
  return catalogState.dishOfDay
}
