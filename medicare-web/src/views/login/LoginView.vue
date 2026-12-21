<template>
  <div class="login-page">
    <aside class="login-page__brand">
      <div class="login-page__brand-inner">
        <div class="login-page__brand-logo">
          <el-icon :size="28"><FirstAidKit /></el-icon>
        </div>
        <div class="login-page__brand-name">MediCare</div>
        <h1 class="login-page__brand-title">智慧医疗门诊管理系统</h1>
      </div>

      <!-- 门诊主题动效：纯装饰，屏幕阅读器忽略 -->
      <div class="login-page__clinic" aria-hidden="true">
        <div class="clinic-scene">
          <svg class="clinic-scene__ecg" viewBox="0 0 520 140" preserveAspectRatio="none">
            <path
              class="clinic-scene__ecg-track"
              pathLength="100"
              d="M0 72 H78 L88 72 L98 34 L112 114 L126 55 L136 72 H232 L246 72 L258 44 L272 100 L286 60 L298 72 H372 L385 72 L398 28 L414 118 L428 50 L440 72 H520"
            />
            <path
              class="clinic-scene__ecg-pulse"
              pathLength="100"
              d="M0 72 H78 L88 72 L98 34 L112 114 L126 55 L136 72 H232 L246 72 L258 44 L272 100 L286 60 L298 72 H372 L385 72 L398 28 L414 118 L428 50 L440 72 H520"
            />
          </svg>

          <span class="clinic-float clinic-float--cross">
            <svg viewBox="0 0 32 32"><path d="M12 3h8v9h9v8h-9v9h-8v-9H3v-8h9z" /></svg>
          </span>
          <span class="clinic-float clinic-float--capsule">
            <svg viewBox="0 0 84 40" fill="none" stroke="currentColor" stroke-width="2.4">
              <g transform="rotate(-24 42 20)">
                <rect x="4" y="6" width="76" height="28" rx="14" fill="rgba(255,255,255,.08)" />
                <path d="M42 6v28" />
              </g>
            </svg>
          </span>
          <span class="clinic-float clinic-float--pill">
            <svg viewBox="0 0 32 32"><circle cx="16" cy="16" r="12" /><path d="M16 4a12 12 0 0 0 0 24z" /></svg>
          </span>
          <span class="clinic-float clinic-float--plus">+</span>
          <span class="clinic-float clinic-float--dot"></span>
          <span class="clinic-float clinic-float--stethoscope">
            <svg viewBox="0 0 72 72" fill="none" stroke="currentColor" stroke-width="4" stroke-linecap="round" stroke-linejoin="round">
              <path d="M20 8v20a13 13 0 0 0 26 0V8" />
              <path d="M14 8h12M40 8h12" />
              <path d="M33 41v8a13 13 0 0 0 26 0v-7" />
              <circle cx="59" cy="38" r="6" />
            </svg>
          </span>

          <div class="clinic-pulse">
            <span class="clinic-pulse__ring"></span>
            <span class="clinic-pulse__ring clinic-pulse__ring--delay"></span>
            <span class="clinic-pulse__core">
              <el-icon :size="36"><FirstAidKit /></el-icon>
            </span>
            <span class="clinic-pulse__heart">
              <svg viewBox="0 0 32 30"><path d="M16 27C8 21 3 16 3 10.5 3 6.5 6 4 9.5 4 12 4 14.5 5.5 16 8c1.5-2.5 4-4 6.5-4C26 4 29 6.5 29 10.5 29 16 24 21 16 27z" /></svg>
            </span>
          </div>
        </div>
      </div>

      <ol class="clinic-flow" aria-label="门诊服务流程">
        <li v-for="(step, index) in flowSteps" :key="step.label" class="clinic-flow__step" :style="{ '--i': index }">
          <span class="clinic-flow__dot">
            <el-icon :size="18"><component :is="step.icon" /></el-icon>
          </span>
          <span class="clinic-flow__label">{{ step.label }}</span>
        </li>
      </ol>
    </aside>

    <main class="login-page__main">
      <section
        class="login-page__card"
        :class="{ 'login-page__card--shake': isShaking }"
        aria-labelledby="login-title"
      >
        <header class="login-page__header">
          <h2 id="login-title" class="login-page__title">账号登录</h2>
        </header>

        <el-form
          ref="formRef"
          class="login-page__form"
          :model="form"
          :rules="rules"
          label-width="0"
          @submit.prevent="handleLogin"
        >
          <el-form-item prop="username">
            <label class="login-page__label" for="login-username">用户名</label>
            <el-input
              id="login-username"
              v-model="form.username"
              name="username"
              autocomplete="username"
              placeholder="请输入用户名"
              size="large"
              data-testid="login-username"
            >
              <template #prefix>
                <el-icon><User /></el-icon>
              </template>
            </el-input>
          </el-form-item>

          <el-form-item prop="password">
            <label class="login-page__label" for="login-password">密码</label>
            <el-input
              id="login-password"
              v-model="form.password"
              name="password"
              autocomplete="current-password"
              type="password"
              placeholder="请输入密码"
              size="large"
              show-password
              data-testid="login-password"
            >
              <template #prefix>
                <el-icon><Lock /></el-icon>
              </template>
            </el-input>
          </el-form-item>

          <el-form-item prop="captcha">
            <label class="login-page__label" for="login-captcha">人机校验</label>
            <div class="login-page__captcha">
              <button
                type="button"
                class="login-page__captcha-question"
                aria-label="刷新人机校验题目"
                data-testid="login-captcha-question"
                @click="refreshCaptcha"
              >
                <span>{{ captchaQuestion }}</span>
                <el-icon><Refresh /></el-icon>
              </button>
              <el-input
                id="login-captcha"
                v-model="form.captcha"
                name="captcha"
                inputmode="numeric"
                autocomplete="off"
                placeholder="请输入计算结果"
                size="large"
                data-testid="login-captcha"
              >
                <template #prefix>
                  <el-icon><CircleCheck /></el-icon>
                </template>
              </el-input>
            </div>
          </el-form-item>

          <el-button
            type="primary"
            size="large"
            native-type="submit"
            :loading="isLoading"
            class="login-page__submit"
            data-testid="login-submit"
          >
            <span>{{ isLoading ? '正在登录' : '登录' }}</span>
          </el-button>
        </el-form>

        <p class="login-page__hint">如忘记密码，请联系系统管理员重置。</p>
      </section>

    </main>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import type { FormInstance } from 'element-plus'
import { login } from '../../api/auth'
import { useUserStore } from '../../stores/user'

const router = useRouter()
const userStore = useUserStore()
const formRef = ref<FormInstance>()
const isLoading = ref(false)
const isShaking = ref(false)

const flowSteps = [
  { icon: 'Calendar', label: '预约挂号' },
  { icon: 'User', label: '医生接诊' },
  { icon: 'Document', label: '病历处方' },
  { icon: 'FirstAidKit', label: '药房取药' },
]

const form = reactive({
  username: '',
  password: '',
  captcha: '',
})

const captchaAnswer = ref(0)
const captchaQuestion = ref('')

function refreshCaptcha() {
  const first = 3 + Math.floor(Math.random() * 7)
  const second = 2 + Math.floor(Math.random() * 8)
  captchaAnswer.value = first + second
  captchaQuestion.value = `${first} + ${second} = ?`
  form.captcha = ''
}

function validateCaptcha(_rule: unknown, value: string, callback: (error?: Error) => void) {
  if (!value) {
    callback(new Error('请输入人机校验结果'))
    return
  }
  if (Number(value) !== captchaAnswer.value) {
    callback(new Error('校验结果不正确，请重新计算'))
    refreshCaptcha()
    return
  }
  callback()
}

const rules = {
  username: [{ required: true, message: '请输入用户名', trigger: ['blur', 'change'] }],
  password: [{ required: true, message: '请输入密码', trigger: ['blur', 'change'] }],
  captcha: [{ validator: validateCaptcha, trigger: 'blur' }],
}

onMounted(() => {
  refreshCaptcha()
})

function triggerShake() {
  isShaking.value = true
  window.setTimeout(() => {
    isShaking.value = false
  }, 500)
}

async function handleLogin() {
  if (isLoading.value) return

  const isValid = await formRef.value?.validate().catch(() => false)
  if (!isValid) {
    triggerShake()
    return
  }

  isLoading.value = true
  try {
    // 验证码只在前端校验，不进入登录请求体（后端 LoginRequest 拒绝未知字段）。
    const response = await login({ username: form.username, password: form.password })
    userStore.setUser(response.data)
    ElMessage.success('登录成功')
    router.push('/')
  } catch {
    triggerShake()
  } finally {
    isLoading.value = false
  }
}
</script>

<style scoped>
.login-page {
  --login-ink: #1f2a37;
  --login-muted: #667085;
  --login-border: #e4e7ec;
  --login-surface: #f6f8fa;
  --login-brand: #0b4a45;
  --login-brand-light: #12655d;
  --login-accent: #d8b26a;

  display: grid;
  grid-template-columns: minmax(420px, 46%) 1fr;
  min-height: 100vh;
  min-height: 100dvh;
  background: var(--login-surface);
  color: var(--login-ink);
}

/* ---------- 品牌区 ---------- */
.login-page__brand {
  position: relative;
  display: flex;
  flex-direction: column;
  padding: 44px clamp(28px, 4vw, 56px) 26px;
  overflow: hidden;
  color: #f2f7f6;
  background:
    linear-gradient(160deg, rgba(255, 255, 255, 0.06), transparent 42%),
    var(--login-brand);
}

.login-page__brand::before {
  position: absolute;
  inset: 0;
  content: '';
  background-image:
    linear-gradient(rgba(255, 255, 255, 0.045) 1px, transparent 1px),
    linear-gradient(90deg, rgba(255, 255, 255, 0.045) 1px, transparent 1px);
  background-size: 48px 48px;
  mask-image: linear-gradient(180deg, rgba(0, 0, 0, 0.9), transparent 88%);
  pointer-events: none;
}

.login-page__brand-inner {
  position: relative;
  z-index: 1;
  max-width: 460px;
}

.login-page__brand-logo {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 52px;
  height: 52px;
  margin-bottom: 20px;
  color: var(--login-brand);
  background: var(--login-accent);
  border-radius: 12px;
}

.login-page__brand-name {
  font-size: 22px;
  font-weight: 600;
  letter-spacing: 0.02em;
}

.login-page__brand-title {
  margin: 12px 0 0;
  font-size: 30px;
  font-weight: 600;
  line-height: 1.35;
  letter-spacing: 0.01em;
}

/* ---------- 门诊主题动效 ---------- */
.login-page__clinic {
  position: relative;
  display: flex;
  flex: 1;
  align-items: center;
  justify-content: center;
  min-height: 240px;
  margin: 6px 0;
}

.login-page__clinic::before {
  position: absolute;
  inset: 4% -6%;
  content: '';
  background: radial-gradient(circle at 50% 52%, rgba(64, 164, 148, 0.42), transparent 64%);
  pointer-events: none;
}

.clinic-scene {
  position: relative;
  width: 100%;
  height: 100%;
  min-height: 240px;
}

.clinic-scene__ecg {
  position: absolute;
  top: 50%;
  left: -7%;
  width: 114%;
  height: 148px;
  overflow: visible;
  transform: translateY(-50%);
  pointer-events: none;
}

.clinic-scene__ecg-track,
.clinic-scene__ecg-pulse {
  fill: none;
  stroke-linecap: round;
  stroke-linejoin: round;
  vector-effect: non-scaling-stroke;
}

.clinic-scene__ecg-track {
  stroke: rgba(255, 255, 255, 0.16);
  stroke-width: 1.2;
}

.clinic-scene__ecg-pulse {
  stroke: var(--login-accent);
  stroke-width: 2.6;
  stroke-dasharray: 16 84;
  stroke-dashoffset: 100;
  filter: drop-shadow(0 0 6px rgba(232, 201, 140, 0.6));
  animation: clinic-ecg 4.8s linear infinite;
}

.clinic-float {
  position: absolute;
  display: inline-flex;
  line-height: 1;
  color: var(--login-accent);
  pointer-events: none;
  animation: clinic-float 6.4s ease-in-out infinite;
}

.clinic-float svg {
  display: block;
  width: 100%;
  height: 100%;
  fill: currentColor;
}

.clinic-float--cross {
  top: 12%;
  left: 5%;
  width: 34px;
  height: 34px;
  color: rgba(232, 201, 140, 0.9);
  animation-duration: 6.8s;
}

.clinic-float--capsule {
  top: 12%;
  right: 0;
  width: 86px;
  height: 42px;
  color: rgba(188, 224, 216, 0.88);
  animation-duration: 7.4s;
  animation-delay: -1.6s;
}

.clinic-float--capsule svg {
  fill: none;
}

.clinic-float--pill {
  bottom: 2%;
  left: 7%;
  width: 34px;
  height: 34px;
  color: rgba(232, 201, 140, 0.82);
  animation-duration: 8s;
  animation-delay: -3.1s;
}

.clinic-float--plus {
  top: 38%;
  left: 1%;
  font-size: 24px;
  font-weight: 300;
  color: rgba(255, 255, 255, 0.42);
  animation-duration: 5.6s;
  animation-delay: -2s;
}

.clinic-float--dot {
  right: 6%;
  bottom: 14%;
  width: 10px;
  height: 10px;
  background: var(--login-accent);
  border-radius: 50%;
  box-shadow: 0 0 12px rgba(232, 201, 140, 0.8);
  animation-duration: 4.4s;
  animation-delay: -0.8s;
}

.clinic-float--stethoscope {
  right: 9%;
  bottom: 0;
  width: 66px;
  height: 66px;
  color: rgba(206, 233, 227, 0.72);
  transform: rotate(8deg);
  animation-duration: 7.8s;
  animation-delay: -2.4s;
}

.clinic-float--stethoscope svg {
  fill: none;
}

.clinic-pulse {
  position: absolute;
  top: 50%;
  left: 50%;
  width: 136px;
  height: 136px;
  transform: translate(-50%, -50%);
}

.clinic-pulse__ring {
  position: absolute;
  inset: 0;
  border: 1px solid rgba(232, 201, 140, 0.55);
  border-radius: 50%;
  animation: clinic-ring 3.6s ease-out infinite;
}

.clinic-pulse__ring--delay {
  animation-delay: 1.8s;
}

.clinic-pulse__core {
  position: relative;
  z-index: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  width: 100%;
  height: 100%;
  color: #f0d49b;
  background: radial-gradient(circle at 32% 26%, #2b9184, #0d5952 72%);
  border: 1px solid rgba(232, 201, 140, 0.42);
  border-radius: 50%;
  box-shadow:
    0 22px 54px rgba(2, 26, 24, 0.42),
    inset 0 1px 0 rgba(255, 255, 255, 0.2);
  animation: clinic-beat 2.8s ease-in-out infinite;
}

.clinic-pulse__heart {
  position: absolute;
  right: -4px;
  bottom: 2px;
  z-index: 2;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 38px;
  height: 38px;
  color: var(--login-brand);
  background: var(--login-accent);
  border: 3px solid #0d5952;
  border-radius: 50%;
  box-shadow: 0 6px 16px rgba(2, 26, 24, 0.35);
  animation: clinic-heart 1.4s ease-in-out infinite;
}

.clinic-pulse__heart svg {
  width: 20px;
  height: 19px;
  fill: currentColor;
}

.clinic-flow {
  position: relative;
  z-index: 1;
  display: flex;
  gap: 6px;
  justify-content: space-between;
  padding: 0;
  margin: 0;
  list-style: none;
}

.clinic-flow::before {
  position: absolute;
  top: 17px;
  right: 18px;
  left: 18px;
  height: 1px;
  content: '';
  background: linear-gradient(90deg, rgba(255, 255, 255, 0.1), rgba(255, 255, 255, 0.26), rgba(255, 255, 255, 0.1));
}

.clinic-flow__step {
  position: relative;
  z-index: 1;
  display: flex;
  flex: 1;
  flex-direction: column;
  align-items: center;
  gap: 8px;
}

.clinic-flow__dot {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 36px;
  height: 36px;
  color: rgba(236, 245, 243, 0.82);
  background: rgba(11, 74, 69, 0.96);
  border: 1px solid rgba(255, 255, 255, 0.24);
  border-radius: 50%;
  animation: clinic-step 5.2s ease-in-out infinite;
  animation-delay: calc(var(--i, 0) * 1.3s);
}

.clinic-flow__label {
  font-size: 12.5px;
  letter-spacing: 0.06em;
  color: rgba(236, 245, 243, 0.82);
  white-space: nowrap;
}

@keyframes clinic-ecg {
  from {
    stroke-dashoffset: 100;
  }
  to {
    stroke-dashoffset: 0;
  }
}

@keyframes clinic-ring {
  0% {
    opacity: 0.55;
    transform: scale(0.84);
  }
  72%,
  100% {
    opacity: 0;
    transform: scale(2.05);
  }
}

@keyframes clinic-beat {
  0%,
  24%,
  48%,
  100% {
    transform: scale(1);
  }
  10% {
    transform: scale(1.06);
  }
  34% {
    transform: scale(1.035);
  }
}

@keyframes clinic-heart {
  0%,
  100% {
    transform: scale(1);
  }
  30% {
    transform: scale(1.16);
  }
  60% {
    transform: scale(0.96);
  }
}

@keyframes clinic-float {
  0%,
  100% {
    translate: 0 0;
  }
  50% {
    translate: 0 -10px;
  }
}

@keyframes clinic-step {
  0%,
  25%,
  100% {
    color: rgba(236, 245, 243, 0.82);
    background: rgba(11, 74, 69, 0.96);
    border-color: rgba(255, 255, 255, 0.24);
    box-shadow: none;
    transform: translateY(0);
  }
  8%,
  17% {
    color: var(--login-brand);
    background: var(--login-accent);
    border-color: transparent;
    box-shadow: 0 0 0 6px rgba(216, 178, 106, 0.16);
    transform: translateY(-3px);
  }
}

/* ---------- 登录表单区 ---------- */
.login-page__main {
  display: flex;
  flex-direction: column;
  justify-content: center;
  align-items: center;
  padding: 48px 32px 24px;
}

.login-page__card {
  width: min(400px, 100%);
  padding: 40px 40px 32px;
  background: #ffffff;
  border: 1px solid var(--login-border);
  border-radius: 12px;
  box-shadow: 0 1px 2px rgba(16, 24, 40, 0.04);
}

.login-page__card.login-page__card--shake {
  animation: login-shake 0.42s ease;
}

.login-page__header {
  margin-bottom: 28px;
}

.login-page__title {
  margin: 0;
  font-size: 24px;
  font-weight: 600;
  color: var(--login-ink);
}

.login-page__form :deep(.el-form-item) {
  margin-bottom: 20px;
}

.login-page__label {
  display: block;
  margin-bottom: 8px;
  font-size: 13px;
  font-weight: 500;
  color: var(--login-ink);
}

.login-page__form :deep(.el-input__wrapper) {
  padding: 4px 12px;
  border-radius: 6px;
  box-shadow: 0 0 0 1px var(--login-border) inset;
}

.login-page__form :deep(.el-input__wrapper.is-focus) {
  box-shadow: 0 0 0 1px var(--login-brand-light) inset;
}

.login-page__captcha {
  display: grid;
  grid-template-columns: 132px 1fr;
  gap: 12px;
  width: 100%;
}

.login-page__captcha-question {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  height: 40px;
  padding: 0 12px;
  font-family: ui-monospace, sfmono-regular, menlo, monospace;
  font-size: 14px;
  color: var(--login-brand-light);
  cursor: pointer;
  background: #f2f7f6;
  border: 1px solid var(--login-border);
  border-radius: 6px;
  transition: border-color 0.15s ease;
}

.login-page__captcha-question:hover {
  border-color: var(--login-brand-light);
}

.login-page__submit {
  width: 100%;
  height: 44px;
  margin-top: 4px;
  font-size: 15px;
  letter-spacing: 0.02em;
  border-radius: 6px;
}

.login-page__hint {
  margin: 20px 0 0;
  font-size: 12px;
  line-height: 1.7;
  color: #475467;
  text-align: center;
}

@keyframes login-shake {
  0%,
  100% {
    transform: translateX(0);
  }
  25% {
    transform: translateX(-6px);
  }
  75% {
    transform: translateX(6px);
  }
}

@media (prefers-reduced-motion: reduce) {
  .login-page__card.login-page__card--shake {
    animation: none;
  }

  .clinic-scene__ecg-pulse,
  .clinic-float,
  .clinic-pulse__core,
  .clinic-pulse__heart,
  .clinic-pulse__ring,
  .clinic-flow__dot {
    animation: none;
  }

  .clinic-scene__ecg-pulse {
    stroke-dasharray: 100 0;
    stroke-dashoffset: 0;
  }

  .clinic-pulse__ring--delay {
    display: none;
  }
}

@media (max-width: 960px) {
  .login-page {
    grid-template-columns: 1fr;
  }

  .login-page__brand {
    padding: 32px 28px;
  }

  .login-page__clinic,
  .clinic-flow {
    display: none;
  }

  .login-page__brand-title {
    margin-bottom: 0;
    font-size: 24px;
  }

  .login-page__main {
    padding: 32px 20px;
  }
}
</style>
