<template>
  <div class="dashboard">
    <PageHeader title="门诊概览" />

    <el-alert
      v-if="loadError"
      :title="loadError"
      type="error"
      show-icon
      :closable="false"
      class="dashboard__alert"
    />

    <div class="stat-grid" data-testid="dashboard-stat-grid">
      <StatCard
        icon="Calendar"
        label="今日挂号"
        :value="stats.todayRegCount"
        color="#0f766e"
        data-testid="dashboard-stat-today-reg"
      />
      <StatCard
        icon="Clock"
        label="候诊人数"
        :value="stats.waitingCount"
        color="#b45309"
        data-testid="dashboard-stat-waiting"
      />
      <StatCard
        icon="Box"
        label="库存预警"
        :value="stats.stockAlertCount"
        color="#b91c1c"
        :variant="stats.stockAlertCount > 0 ? 'alert' : 'default'"
        data-testid="dashboard-stat-stock-alert"
      />
      <StatCard
        v-if="isDoctor"
        icon="CircleCheck"
        label="今日已接诊"
        :value="stats.completedCount"
        color="#2563eb"
        data-testid="dashboard-stat-completed"
      />
      <StatCard
        v-if="isPharmacist"
        icon="Goods"
        label="待配药"
        :value="stats.pendingDispenseCount"
        color="#6d28d9"
        data-testid="dashboard-stat-pending-dispense"
      />
    </div>

    <div class="dashboard-content">
      <div class="chart-row">
        <el-card class="chart-card" shadow="hover">
          <template #header>
            <span class="chart-title">近 7 日挂号趋势</span>
          </template>
          <div class="chart-body">
            <div ref="trendChartRef" class="chart-container" />
            <span v-if="!stats.regTrend.length" class="chart-empty">暂无挂号数据</span>
          </div>
        </el-card>

        <el-card class="chart-card" shadow="hover">
          <template #header>
            <span class="chart-title">科室挂号分布</span>
          </template>
          <div class="chart-body">
            <div ref="deptChartRef" class="chart-container" />
            <span v-if="!stats.deptRegDistribution.length" class="chart-empty">暂无科室挂号数据</span>
          </div>
        </el-card>
      </div>

      <div class="chart-row">
        <el-card
          class="chart-card"
          shadow="hover"
        >
          <template #header>
            <span class="chart-title">低库存药品 Top5</span>
          </template>
          <div class="chart-body">
            <div ref="stockChartRef" class="chart-container" />
            <span v-if="!stats.lowStockTopN.length" class="chart-empty">暂无低库存药品</span>
          </div>
        </el-card>

        <el-card class="chart-card" shadow="hover">
          <template #header>
            <span class="chart-title">快捷操作</span>
          </template>
          <div class="quick-actions">
            <button
              v-for="action in quickActions"
              :key="action.path"
              type="button"
              class="action-item"
              @click="$router.push(action.path)"
            >
              <div class="action-icon">
                <el-icon :size="18">
                  <component :is="action.icon" />
                </el-icon>
              </div>
              <div class="action-info">
                <div class="action-title">{{ action.title }}</div>
                <div class="action-desc">{{ action.desc }}</div>
              </div>
              <el-icon class="action-arrow" color="#94a3b8">
                <ArrowRight />
              </el-icon>
            </button>
          </div>
        </el-card>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref, onMounted, computed, nextTick, onUnmounted } from 'vue'
import { useRoute } from 'vue-router'
import { useUserStore } from '../../stores/user'
import { getDashboardStats } from '../../api/user'
import PageHeader from '../../components/PageHeader.vue'
import { useDataChanged } from '../../composables/useDataChange'
import StatCard from '../../components/StatCard.vue'
import * as echarts from 'echarts/core'
import { LineChart, PieChart, BarChart } from 'echarts/charts'
import { GridComponent, TooltipComponent, LegendComponent } from 'echarts/components'
import { CanvasRenderer } from 'echarts/renderers'
import type { ECharts } from 'echarts/core'

// 只注册用到的图表与组件，避免把全部 ECharts 打进首页包（约 1MB → 300KB 级）
echarts.use([LineChart, PieChart, BarChart, GridComponent, TooltipComponent, LegendComponent, CanvasRenderer])
import {
  Calendar, Clock, Box, CircleCheck, Goods, TakeawayBox,
  ArrowRight, User, Document, FirstAidKit, Setting
} from '@element-plus/icons-vue'

const route = useRoute()
const userStore = useUserStore()

const loadError = ref('')
const chartList: ECharts[] = []
let resizeObserver: ResizeObserver | null = null

const stats = ref({
  todayRegCount: 0,
  waitingCount: 0,
  stockAlertCount: 0,
  completedCount: 0,
  pendingDispenseCount: 0,
  regTrend: [] as { date: string; count: number }[],
  deptRegDistribution: [] as { deptName: string; count: number }[],
  lowStockTopN: [] as { medicineId: number; name: string; stock: number; safetyStock: number }[]
})

const isDoctor = computed(() => userStore.currentUser?.role === 'doctor')
const isPharmacist = computed(() => userStore.currentUser?.role === 'pharmacist')

const quickActions = computed(() => {
  const role = userStore.currentUser?.role
  const all = [
    { title: '患者挂号', desc: '为患者办理挂号业务', icon: 'User', path: '/registration', roles: ['admin', 'doctor', 'pharmacist'] },
    { title: '医生工作站', desc: '叫号、接诊与书写病历', icon: 'FirstAidKit', path: '/workstation', roles: ['admin', 'doctor'] },
    { title: '病历管理', desc: '查询与维护病历记录', icon: 'Document', path: '/medical-records', roles: ['admin', 'doctor', 'pharmacist'] },
    { title: '药品库存', desc: '药品目录、入库与库存预警', icon: 'Box', path: '/pharmacy', roles: ['admin', 'pharmacist'] },
    { title: '处方管理', desc: '处方审核与发药', icon: 'Goods', path: '/prescriptions', roles: ['admin', 'pharmacist', 'doctor'] },
    { title: '基础数据', desc: '科室、医生与排班维护', icon: 'Setting', path: '/basic-data', roles: ['admin'] }
  ]
  return all.filter(a => a.roles.includes(role || ''))
})

const trendChartRef = ref<HTMLElement>()
const deptChartRef = ref<HTMLElement>()
const stockChartRef = ref<HTMLElement>()
let trendChart: ECharts | null = null
let deptChart: ECharts | null = null
let stockChart: ECharts | null = null

function initTrendChart() {
  trendChart?.dispose()
  trendChart = null
  if (!trendChartRef.value || !stats.value.regTrend.length) return
  trendChart = echarts.init(trendChartRef.value)
  chartList.push(trendChart)
  const dates = stats.value.regTrend.map(d => d.date)
  const counts = stats.value.regTrend.map(d => d.count)
  trendChart.setOption({
    tooltip: { trigger: 'axis' },
    grid: { left: 40, right: 20, top: 20, bottom: 30 },
    xAxis: { type: 'category', data: dates, axisLine: { lineStyle: { color: '#cbd5e1' } }, axisLabel: { color: '#64748b' } },
    yAxis: { type: 'value', splitLine: { lineStyle: { color: '#e2e8f0' } }, axisLabel: { color: '#64748b' } },
    series: [{
      data: counts,
      type: 'line',
      smooth: true,
      symbol: 'circle',
      symbolSize: 8,
      itemStyle: { color: '#0f766e' },
      lineStyle: { width: 2, color: '#0f766e' },
      areaStyle: {
        color: {
          type: 'linear', x: 0, y: 0, x2: 0, y2: 1,
          colorStops: [
            { offset: 0, color: 'rgba(15, 118, 110, 0.22)' },
            { offset: 1, color: 'rgba(15, 118, 110, 0.01)' }
          ]
        }
      }
    }]
  })
}

function initDeptChart() {
  deptChart?.dispose()
  deptChart = null
  if (!deptChartRef.value || !stats.value.deptRegDistribution.length) return
  deptChart = echarts.init(deptChartRef.value)
  chartList.push(deptChart)
  const colors = ['#0F9F8F', '#3B82F6', '#F59E0B', '#EF4444', '#8B5CF6', '#10B981', '#6366F1']
  deptChart.setOption({
    tooltip: { trigger: 'item' },
    legend: { bottom: 0, itemWidth: 10, itemHeight: 10, textStyle: { color: '#64748b', fontSize: 12 } },
    series: [{
      type: 'pie',
      radius: ['40%', '70%'],
      center: ['50%', '45%'],
      avoidLabelOverlap: true,
      itemStyle: { borderRadius: 6, borderColor: '#fff', borderWidth: 2 },
      label: { show: true, formatter: '{b}\n{c}人', color: '#334155', fontSize: 12 },
      labelLine: { length: 10, length2: 10 },
      data: stats.value.deptRegDistribution.map((d, i) => ({
        name: d.deptName,
        value: d.count,
        itemStyle: { color: colors[i % colors.length] }
      }))
    }]
  })
}

function initStockChart() {
  stockChart?.dispose()
  stockChart = null
  if (!stockChartRef.value || !stats.value.lowStockTopN.length) return
  stockChart = echarts.init(stockChartRef.value)
  chartList.push(stockChart)
  const names = stats.value.lowStockTopN.map(d => d.name)
  const stocks = stats.value.lowStockTopN.map(d => d.stock)
  const safetyStocks = stats.value.lowStockTopN.map(d => d.safetyStock)
  stockChart.setOption({
    tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
    legend: { data: ['当前库存', '安全库存'], bottom: 0, textStyle: { color: '#64748b', fontSize: 12 } },
    grid: { left: 80, right: 20, top: 20, bottom: 40 },
    xAxis: { type: 'value', splitLine: { lineStyle: { color: '#e2e8f0' } }, axisLabel: { color: '#64748b' } },
    yAxis: { type: 'category', data: names, axisLine: { lineStyle: { color: '#cbd5e1' } }, axisLabel: { color: '#64748b' } },
    series: [
      { name: '当前库存', type: 'bar', data: stocks, itemStyle: { color: '#EF4444', borderRadius: [0, 4, 4, 0] }, barWidth: 12 },
      { name: '安全库存', type: 'bar', data: safetyStocks, itemStyle: { color: '#cbd5e1', borderRadius: [0, 4, 4, 0] }, barWidth: 12 }
    ]
  })
}

function resizeCharts() {
  chartList.forEach((chart) => chart.resize())
}

async function loadDashboard() {
  loadError.value = ''
  try {
    const res = await getDashboardStats()
    stats.value = res.data
    await nextTick()
    chartList.length = 0
    initTrendChart()
    initDeptChart()
    initStockChart()
    resizeCharts()
  } catch {
    loadError.value = '门诊概览数据加载失败，请稍后刷新重试'
  }
}

useDataChanged(() => { void loadDashboard() }, ['dashboard'])

onMounted(async () => {
  window.addEventListener('resize', resizeCharts)
  resizeObserver = new ResizeObserver(resizeCharts)
  resizeObserver.observe(document.querySelector('.dashboard') || document.body)
  await loadDashboard()
})

onUnmounted(() => {
  window.removeEventListener('resize', resizeCharts)
  resizeObserver?.disconnect()
  resizeObserver = null
  trendChart?.dispose()
  deptChart?.dispose()
  stockChart?.dispose()
  chartList.length = 0
})
</script>

<style scoped>
.dashboard {
  padding: 0;
}

.stat-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(200px, 1fr));
  gap: var(--space-lg);
  margin-bottom: var(--space-xl);
}

.dashboard-content {
  display: flex;
  flex-direction: column;
  gap: var(--space-xl);
}

.chart-row {
  display: grid;
  grid-template-columns: repeat(2, 1fr);
  gap: var(--space-lg);
}

.chart-card {
  overflow: hidden;
  border-radius: var(--radius-card);
}

.chart-title {
  font-size: var(--font-size-md);
  font-weight: 600;
  color: var(--text-primary);
}

.dashboard__alert {
  margin-bottom: var(--space-lg);
}

.chart-body {
  position: relative;
}

.chart-empty {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--text-muted);
  font-size: var(--font-size-sm);
}

.chart-container {
  width: 100%;
  height: 260px;
}

.quick-actions {
  display: flex;
  flex-direction: column;
  gap: var(--space-sm);
  padding: var(--space-sm) 0;
}

.action-item {
  display: flex;
  align-items: center;
  gap: var(--space-md);
  padding: 10px var(--space-md);
  width: 100%;
  cursor: pointer;
  border: 1px solid transparent;
  border-radius: var(--radius-button);
  background: transparent;
  color: inherit;
  font: inherit;
  text-align: left;
  transition: background-color 0.15s ease, border-color 0.15s ease;
}

.action-item:hover {
  background: var(--bg-hover);
  border-color: var(--border-color);
}

.action-icon {
  display: flex;
  flex-shrink: 0;
  align-items: center;
  justify-content: center;
  width: 36px;
  height: 36px;
  color: var(--color-primary);
  background: var(--color-primary-light);
  border-radius: 8px;
}

.action-info {
  flex: 1;
  min-width: 0;
}

.action-title {
  font-size: var(--font-size-sm);
  font-weight: 600;
  color: var(--text-primary);
}

.action-desc {
  font-size: var(--font-size-xs);
  color: var(--text-muted);
  margin-top: 2px;
}

.action-arrow {
  flex-shrink: 0;
  color: var(--text-muted) !important;
}

@media (max-width: 768px) {
  .chart-row {
    grid-template-columns: 1fr;
  }

  .stat-grid {
    grid-template-columns: 1fr;
  }
}
</style>
