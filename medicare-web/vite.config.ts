import { fileURLToPath, URL } from 'node:url'
import { defineConfig, loadEnv, type Plugin } from 'vite'
import vue from '@vitejs/plugin-vue'

// 默认后端地址 = 本项目 app profile 的 backend 容器（compose 映射 127.0.0.1:18080）。
// 覆盖优先级：进程环境变量 > .env.development.local > .env.development > .env > 此处默认值。
const DEFAULT_PROXY_TARGET = 'http://127.0.0.1:18080'

// 启动时打印实际代理目标，方便排查 ECONNREFUSED 到底打到了哪个端口。
function logProxyTarget(target: string): Plugin {
  return {
    name: 'medicare:log-proxy-target',
    configureServer() {
      // 这条日志是给人看排错线索的（ECONNREFUSED 时第一眼确认打到哪），不是调试残留。
      // eslint-disable-next-line no-console
      console.log(`[medicare-web] /api -> ${target}`)
    },
  }
}

// 前端开发服务器配置。
// 约束（SPEC §3 / A2）：dev 容器通过轮询挂载卷感知源码变化；端口占用必须直接失败，
// 不允许 Vite 静默换端口导致 dev-env.sh 探测到错误的地址。
export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), '')
  const proxyTarget = env.VITE_PROXY_TARGET || DEFAULT_PROXY_TARGET

  return {
    plugins: [vue(), logProxyTarget(proxyTarget)],
    resolve: {
      alias: {
        '@': fileURLToPath(new URL('./src', import.meta.url)),
      },
    },
    server: {
      host: true,
      port: 5173,
      strictPort: true,
      watch: {
        usePolling: true,
        interval: 300,
      },
      proxy: {
        '/api': {
          target: proxyTarget,
          changeOrigin: true,
        },
      },
    },
  }
})
