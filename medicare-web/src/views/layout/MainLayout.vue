<template>
  <el-container class="main-layout">
    <!-- 移动端遮罩 -->
    <div
      v-if="isMobile && !isCollapse"
      class="mobile-overlay"
      aria-hidden="true"
      @click="isCollapse = true"
    />

    <el-aside
      :width="isCollapse ? '64px' : '240px'"
      class="sidebar"
      :class="{ 'sidebar-collapsed': isCollapse, 'sidebar-mobile': isMobile && !isCollapse }"
    >
      <div class="logo">
        <div class="logo-mark">
          <el-icon :size="24" class="logo-icon"><FirstAidKit /></el-icon>
        </div>
        <span v-show="!isCollapse" class="logo-text">MediCare</span>
      </div>
      <el-menu
        :default-active="currentRoute"
        :collapse="isCollapse"
        router
        class="main-menu"
      >
        <el-menu-item
          v-for="item in menuItems"
          :key="item.path"
          :index="item.path"
          :class="'menu-item-' + item.path.replace('/', '')"
          :data-testid="'menu-' + item.path.replace('/', '')"
        >
          <el-icon><component :is="item.icon" /></el-icon>
          <template #title>{{ item.title }}</template>
        </el-menu-item>
      </el-menu>
    </el-aside>

    <el-container class="main-content">
      <el-header class="header" :class="{ 'header-shadow': scrollTop > 10 }">
        <div class="header-left">
          <button
            type="button"
            class="collapse-btn"
            :aria-label="isCollapse ? '展开侧边栏' : '收起侧边栏'"
            :aria-expanded="!isCollapse"
            @click="isCollapse = !isCollapse"
          >
            <el-icon><Fold v-if="!isCollapse" /><Expand v-else /></el-icon>
          </button>
        </div>
        <div class="header-right">
          <span class="header-date">{{ todayDate }}</span>
          <div class="header-user">
            <el-tag size="small" type="info" effect="plain" class="role-tag">{{ roleText }}</el-tag>
            <span class="user-name">{{ userStore.currentUser?.realName }}</span>
          </div>
          <el-button text class="ai-entry" @click="aiVisible = true">
            <el-icon><ChatDotRound /></el-icon>
            <span>AI 助手</span>
          </el-button>
          <el-divider direction="vertical" />
          <el-button text class="logout-btn" @click="handleLogout">
            <el-icon><SwitchButton /></el-icon>
            <span>退出</span>
          </el-button>
        </div>
      </el-header>

      <el-main class="content" @scroll="handleScroll">
        <div class="page-container">
          <Transition name="fade-slide" mode="out-in">
            <router-view />
          </Transition>
        </div>
      </el-main>
    </el-container>
    <AiChatPanel v-model="aiVisible" />
  </el-container>
</template>

<script setup lang="ts">
import { ref, computed, onMounted, onUnmounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useUserStore } from '../../stores/user'
import AiChatPanel from '../../components/AiChatPanel.vue'
import { ChatDotRound } from '@element-plus/icons-vue'
import dayjs from 'dayjs'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()
const isCollapse = ref(false)
const isMobile = ref(false)
const scrollTop = ref(0)
const aiVisible = ref(false)

const currentRoute = computed(() => {
  const parts = route.path.split('/').filter(Boolean)
  return parts.length > 0 ? '/' + parts[0] : '/dashboard'
})

const roleMap: Record<string, string> = { admin: '管理员', doctor: '医生', pharmacist: '药剂师' }
/** 主管理员由服务端 `superAdmin` 标志位判定。 */
const isSuperAdmin = computed(() => userStore.currentUser?.superAdmin === true)
const roleText = computed(() => {
  if (isSuperAdmin.value) return '主管理员'
  return roleMap[userStore.currentUser?.role || ''] || ''
})

const todayDate = computed(() => dayjs().format('YYYY年MM月DD日'))

// 菜单直接从路由表派生，并按 meta.roles 过滤。
// 顺序由 `meta.order` 决定；`meta.hidden` 的布局壳/登录/403/404 不进入菜单。
const allMenuItems = router
  .getRoutes()
  .filter((record) => Boolean(record.meta.title && record.meta.icon) && !record.meta.hidden)
  .sort((a, b) => (a.meta.order ?? 0) - (b.meta.order ?? 0))
  .map((record) => ({
    path: record.path,
    title: record.meta.title ?? '',
    icon: record.meta.icon ?? '',
    roles: record.meta.roles,
  }))

const menuItems = computed(() =>
  allMenuItems.filter((item) => {
    // 主管理员（superAdmin 标志位）可见全部菜单；其余按 meta.roles 匹配角色。
    if (isSuperAdmin.value) return true
    if (!item.roles || item.roles.length === 0) return true
    return userStore.hasRole(...item.roles)
  }),
)

function handleLogout() {
  userStore.clearUser()
  router.push('/login')
}

function handleScroll(e: Event) {
  const target = e.target as HTMLElement
  scrollTop.value = target.scrollTop
}

function checkMobile() {
  isMobile.value = window.innerWidth <= 768
  if (isMobile.value) isCollapse.value = true
}

onMounted(() => {
  checkMobile()
  window.addEventListener('resize', checkMobile)
})

onUnmounted(() => {
  window.removeEventListener('resize', checkMobile)
})
</script>

<style scoped>
.main-layout {
  height: 100vh;
  overflow: hidden;
}

/* ===== 侧边栏 ===== */
.sidebar {
  position: relative;
  z-index: 100;
  display: flex;
  flex-direction: column;
  overflow: hidden;
  background: var(--bg-card);
  border-right: 1px solid var(--border-color);
  transition: width 0.2s ease;
}

.logo {
  display: flex;
  flex-shrink: 0;
  align-items: center;
  gap: 10px;
  height: var(--header-height);
  padding: 0 16px;
  border-bottom: 1px solid var(--divider-color);
}

.logo-mark {
  display: inline-flex;
  flex-shrink: 0;
  align-items: center;
  justify-content: center;
  width: 34px;
  height: 34px;
  color: #ffffff;
  background: var(--color-primary);
  border-radius: 8px;
}

.logo-icon {
  flex-shrink: 0;
  color: currentColor;
}

.logo-text {
  font-size: 17px;
  font-weight: 600;
  line-height: 1.2;
  color: var(--text-primary);
  white-space: nowrap;
}

.main-menu {
  flex: 1;
  padding: 10px 8px;
  overflow-x: hidden;
  overflow-y: auto;
  background: transparent !important;
  border-right: none !important;
  --el-menu-item-height: 42px;
}

.main-menu :deep(.el-menu-item) {
  height: 42px;
  margin: 0 0 2px;
  padding: 0 12px !important;
  font-size: 14px;
  font-weight: 500;
  line-height: 42px;
  color: var(--text-secondary);
  border-radius: 6px;
  transition: background-color 0.15s ease, color 0.15s ease;
}

.main-menu :deep(.el-menu-item .el-icon) {
  width: 18px;
  height: 18px;
  margin-right: 10px;
  color: var(--text-muted);
  background: transparent;
  transition: color 0.15s ease;
}

.main-menu :deep(.el-menu-item:hover) {
  color: var(--text-primary);
  background: var(--bg-hover);
}

.main-menu :deep(.el-menu-item.is-active) {
  color: var(--color-primary) !important;
  background: var(--color-primary-light);
}

.main-menu :deep(.el-menu-item.is-active .el-icon) {
  color: var(--color-primary);
}

.sidebar-collapsed .logo {
  justify-content: center;
  padding: 0;
}

.sidebar-collapsed .main-menu {
  padding: 10px 6px;
}

.sidebar-collapsed .main-menu :deep(.el-menu-item) {
  justify-content: center;
  padding: 0 !important;
}

.sidebar-collapsed .main-menu :deep(.el-menu-item .el-icon) {
  margin-right: 0;
}

/* ===== 顶栏 ===== */
.header {
  display: flex;
  flex-shrink: 0;
  align-items: center;
  justify-content: space-between;
  height: var(--header-height);
  padding: 0 20px;
  background: var(--bg-card);
  border-bottom: 1px solid var(--divider-color);
}

.header-shadow {
  box-shadow: 0 1px 2px rgba(16, 24, 40, 0.04);
}

.header-left {
  display: flex;
  align-items: center;
  gap: 14px;
}

.collapse-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  padding: 4px;
  font-size: 18px;
  color: var(--text-secondary);
  cursor: pointer;
  background: transparent;
  border: none;
  border-radius: 4px;
}

.collapse-btn:focus-visible {
  outline: 2px solid var(--color-primary);
  outline-offset: 2px;
}

.collapse-btn:hover {
  color: var(--text-primary);
  background: var(--bg-hover);
}

.header-right {
  display: flex;
  align-items: center;
  gap: 12px;
}

.header-date {
  font-size: 13px;
  color: var(--text-muted);
  white-space: nowrap;
}

.header-user {
  display: flex;
  align-items: center;
  gap: 8px;
}

.user-name {
  font-size: 14px;
  font-weight: 500;
  color: var(--text-primary);
}

.ai-entry {
  color: var(--text-secondary) !important;
}

.ai-entry:hover {
  color: var(--color-primary) !important;
}

.logout-btn {
  color: var(--text-secondary) !important;
}

.logout-btn:hover {
  color: var(--color-danger) !important;
}

/* ===== 内容区 ===== */
.content {
  padding: 0;
  overflow-y: auto;
  background: var(--bg-page);
}

.page-container {
  box-sizing: border-box;
  width: 100%;
  min-height: calc(100vh - var(--header-height));
  padding: var(--content-padding);
  padding-bottom: 88px;
}

/* ===== 路由过渡 ===== */
.fade-slide-enter-active,
.fade-slide-leave-active {
  transition: opacity 0.15s ease;
}

.fade-slide-enter-from,
.fade-slide-leave-to {
  opacity: 0;
}

/* ===== 移动端抽屉 ===== */
.mobile-overlay {
  position: fixed;
  inset: 0;
  z-index: 99;
  background: rgba(16, 24, 40, 0.35);
}

.sidebar-mobile {
  position: fixed !important;
  top: 0;
  bottom: 0;
  left: 0;
  z-index: 100;
}

@media (prefers-reduced-motion: reduce) {
  .sidebar,
  .main-menu :deep(.el-menu-item),
  .fade-slide-enter-active,
  .fade-slide-leave-active {
    transition: none;
  }
}

@media (max-width: 768px) {
  .sidebar:not(.sidebar-mobile) {
    width: 64px !important;
    flex: 0 0 64px !important;
  }

  .sidebar:not(.sidebar-mobile) .logo-text {
    display: none;
  }

  .header {
    padding: 0 12px;
  }

  .header-date {
    display: none;
  }

  .user-name {
    display: none;
  }

  .page-container {
    padding: 12px;
    padding-bottom: 80px;
  }
}
</style>
