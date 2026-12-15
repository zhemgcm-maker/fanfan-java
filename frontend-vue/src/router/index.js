import { createRouter, createWebHistory } from 'vue-router'

const routes = [
  {
    path: '/',
    name: 'home',
    component: () => import('../views/HomeView.vue'),
    meta: { title: '推荐' }
  },
  {
    path: '/ai',
    name: 'ai',
    component: () => import('../views/AiView.vue'),
    meta: { title: 'AI 聊天' }
  },
  {
    path: '/discover',
    name: 'discover',
    component: () => import('../views/DiscoverView.vue'),
    meta: { title: '发现美食' }
  },
  {
    path: '/discover/shop/:shopId',
    name: 'shop-detail',
    component: () => import('../views/ShopDetailView.vue'),
    meta: { title: '档口菜单', hideNav: true }
  },
  {
    path: '/me',
    name: 'me',
    component: () => import('../views/MeView.vue'),
    meta: { title: '我的' }
  },
  {
    path: '/memory/:section',
    name: 'memory',
    component: () => import('../views/MemoryView.vue'),
    meta: { title: 'AI 记忆', hideNav: true }
  },
  {
    path: '/:pathMatch(.*)*',
    name: 'not-found',
    component: () => import('../views/NotFoundView.vue'),
    meta: { title: '页面不存在', hideNav: true }
  }
]

const router = createRouter({
  history: createWebHistory(),
  routes,
  scrollBehavior(to, from, savedPosition) {
    return savedPosition || { top: 0 }
  }
})

router.afterEach((to) => {
  document.title = to.meta.title
    ? `${to.meta.title} · 饭饭 AI`
    : '饭饭 AI · 今天吃啥'
})

export default router
