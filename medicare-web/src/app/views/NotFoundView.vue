<template>
  <div class="status-page">
    <div class="status-page__badge">404</div>
    <h1 class="status-page__title">页面不存在</h1>
    <p class="status-page__desc">没有找到这个地址对应的页面，链接可能已过期或输入有误。</p>
    <p v-if="route.fullPath" class="status-page__path">
      请求地址：<code>{{ route.fullPath }}</code>
    </p>
    <div class="status-page__actions">
      <el-button type="primary" @click="goHome">返回首页</el-button>
      <el-button @click="goBack">返回上一页</el-button>
    </div>
  </div>
</template>

<script setup lang="ts">
import { useRoute, useRouter } from 'vue-router'

const route = useRoute()
const router = useRouter()

function goHome(): void {
  router.push('/dashboard')
}

function goBack(): void {
  if (typeof window !== 'undefined' && window.history.length > 1) {
    router.back()
    return
  }
  router.push('/dashboard')
}
</script>

<style scoped>
.status-page {
  min-height: 100vh;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 12px;
  padding: 48px 24px;
  background: var(--bg-page, #f5f8fb);
  color: var(--text-primary, #1f2937);
  text-align: center;
}

.status-page__badge {
  font-size: 96px;
  font-weight: 700;
  line-height: 1;
  letter-spacing: 4px;
  color: var(--primary-color, #2f6fed);
  opacity: 0.9;
}

.status-page__title {
  margin: 0;
  font-size: 24px;
  font-weight: 600;
}

.status-page__desc {
  margin: 0;
  max-width: 540px;
  font-size: 14px;
  line-height: 1.7;
  color: var(--text-muted, #5f6f80);
}

.status-page__path {
  margin: 0;
  max-width: 720px;
  font-size: 13px;
  color: var(--text-muted, #5f6f80);
  word-break: break-all;
}

.status-page__path code {
  padding: 2px 6px;
  border-radius: 4px;
  background: var(--bg-subtle, #eef2f7);
  font-family: 'SFMono-Regular', Consolas, monospace;
}

.status-page__actions {
  display: flex;
  gap: 12px;
  margin-top: 8px;
}
</style>
