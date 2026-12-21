import js from '@eslint/js'
import pluginVue from 'eslint-plugin-vue'
import { defineConfigWithVueTs, vueTsConfigs } from '@vue/eslint-config-typescript'

// ESLint 10 flat config（task G1）。
// 目标：新代码（src/shared/**、router/stores/composables、configs）默认受 lint 约束；
// legacy 演示代码按目录豁免，并逐个标注归属任务，迁移完成后从 ignores 删除。
export default defineConfigWithVueTs(
  {
    name: 'medicare/files-to-lint',
    files: ['**/*.{js,mjs,cjs,ts,mts,tsx,vue}'],
  },
  {
    name: 'medicare/ignores',
    ignores: [
      'dist/**',
      'coverage/**',
      'node_modules/**',
      'playwright-report/**',
      'test-results/**',
      '.cache/**',
      // TODO(lane H): 13 个 legacy 视图（H1–H10 逐个重写）暂不纳入 lint。
      // 这些文件是演示系统遗留代码（空 catch、any、超大组件），
      // 在 G1 里重写会与 H 线的 owner 冲突；H 线每迁移一个视图就从这里删一项。
      'src/views/**',
      // TODO(lane G2): legacy axios 封装（13 个模块、72 处 `request.get<any, ...>`）
      // 由 G2 用单一 axios 实例 + openapi-typescript 生成类型替换，届时整目录会消失。
      'src/api/**',
      // TODO(lane H10/G4): AI 面板遗留组件，等 H10 用 src/shared 组件重写后再纳入。
      'src/components/AiChatPanel.vue',
    ],
  },
  js.configs.recommended,
  pluginVue.configs['flat/essential'],
  vueTsConfigs.recommended,
  {
    name: 'medicare/rules',
    rules: {
      // App.vue 是唯一单字组件名，其余组件已多词。
      'vue/multi-word-component-names': 'off',
      // SPEC §5.2 / G4：禁止空 catch，错误必须被处理或上报。
      'no-empty': ['error', { allowEmptyCatch: false }],
      '@typescript-eslint/no-unused-vars': [
        'error',
        { argsIgnorePattern: '^_', varsIgnorePattern: '^_', caughtErrorsIgnorePattern: '^_' },
      ],
      'no-console': 'warn',
      eqeqeq: ['error', 'smart'],
    },
  },
  {
    // 必须放在最后：后面的 config 会覆盖前面的 rule 设置。
    name: 'medicare/dts-shims',
    files: ['**/*.d.ts'],
    rules: {
      // *.vue / element-plus 的 ambient 声明必须用 `{}` + `any`，这是 TS 的惯用写法。
      '@typescript-eslint/no-empty-object-type': 'off',
      '@typescript-eslint/no-explicit-any': 'off',
    },
  },
)
