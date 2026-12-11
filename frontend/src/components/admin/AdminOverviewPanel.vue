<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Refresh } from '@element-plus/icons-vue'
import { adminApi, formatEventDate, formatMoney, fxApi } from '../../api/client'
import { useCurrencyStore } from '../../stores/currency'
import type { DashboardStats, FxRate, RateLimitSnapshot, SlowSqlSnapshot } from '../../types'

const currencyStore = useCurrencyStore()
const loading = ref(false)
const syncingFx = ref(false)
const stats = ref<DashboardStats | null>(null)
const slowSqls = ref<SlowSqlSnapshot | null>(null)
const rateLimits = ref<RateLimitSnapshot | null>(null)
const fxRates = ref<FxRate[]>([])

const endpointRows = computed(() => {
  if (!rateLimits.value?.endpoints) return []
  return Object.entries(rateLimits.value.endpoints).map(([endpoint, m]) => ({
    endpoint,
    allowed: m.allowed,
    blocked: m.blocked,
  }))
})

async function loadAll() {
  loading.value = true
  try {
    const [s, sql, rl, fx] = await Promise.all([
      adminApi.stats(),
      adminApi.slowSqls(),
      adminApi.rateLimits(),
      fxApi.listRates().catch(() => [] as FxRate[]),
    ])
    stats.value = s
    slowSqls.value = sql
    rateLimits.value = rl
    fxRates.value = fx
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '加载概览指标失败')
  } finally {
    loading.value = false
  }
}

async function handleSyncFx() {
  syncingFx.value = true
  try {
    const res = await fxApi.syncRates()
    if (res.fallbackUsed) {
      ElMessage.warning(res.message)
    } else {
      ElMessage.success(`已从 Frankfurter 同步 ${res.updatedCount} 种汇率 (${res.rateDate || ''})`)
    }
    fxRates.value = await fxApi.listRates()
    await currencyStore.loadRates(true)
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '同步汇率失败')
  } finally {
    syncingFx.value = false
  }
}

onMounted(loadAll)
</script>

<template>
  <div class="space-y-6">
    <div class="flex flex-wrap items-center justify-between gap-3">
      <div>
        <h2 class="m-0 text-xl font-bold text-[#161719]">运营概览与系统观测</h2>
        <p class="mt-1 mb-0 text-xs text-[#6f7287]">核心交易汇总、Redis 限流降级统计与 MyBatis 慢 SQL 审计快照</p>
      </div>
      <el-button :icon="Refresh" :loading="loading" @click="loadAll">刷新数据</el-button>
    </div>

    <div v-if="stats" class="grid grid-cols-2 gap-4 lg:grid-cols-3 xl:grid-cols-6">
      <div class="rounded-xl border border-[#eeedf2] bg-white p-4">
        <p class="m-0 text-xs font-medium text-[#6f7287]">上线活动数</p>
        <p class="mt-2 mb-0 text-2xl font-extrabold text-[#161719]">{{ stats.totalEvents }}</p>
      </div>
      <div class="rounded-xl border border-[#eeedf2] bg-white p-4">
        <p class="m-0 text-xs font-medium text-[#6f7287]">总余票库存</p>
        <p class="mt-2 mb-0 text-2xl font-extrabold text-[#161719]">{{ stats.totalRemainingStock }}</p>
      </div>
      <div class="rounded-xl border border-[#eeedf2] bg-white p-4">
        <p class="m-0 text-xs font-medium text-[#6f7287]">已支付订单</p>
        <p class="mt-2 mb-0 text-2xl font-extrabold text-[#161719]">{{ stats.totalPaidOrders }}</p>
      </div>
      <div class="rounded-xl border border-[#eeedf2] bg-white p-4">
        <p class="m-0 text-xs font-medium text-[#6f7287]">成交总营收</p>
        <p class="mt-2 mb-0 text-2xl font-extrabold text-[#d1410c]">{{ formatMoney(stats.totalRevenueCents) }}</p>
      </div>
      <div class="rounded-xl border border-[#eeedf2] bg-white p-4">
        <p class="m-0 text-xs font-medium text-[#6f7287]">已签发电子票</p>
        <p class="mt-2 mb-0 text-2xl font-extrabold text-[#161719]">{{ stats.totalIssuedTickets }}</p>
      </div>
      <div class="rounded-xl border border-[#eeedf2] bg-white p-4">
        <p class="m-0 text-xs font-medium text-[#6f7287]">已入场核销</p>
        <p class="mt-2 mb-0 text-2xl font-extrabold text-emerald-700">{{ stats.totalVerifiedTickets }}</p>
      </div>
    </div>

    <div class="grid gap-6 lg:grid-cols-2">
      <!-- Rate Limit Metrics -->
      <div class="rounded-2xl border border-[#eeedf2] bg-white p-5">
        <div class="mb-4 flex items-center justify-between">
          <h3 class="m-0 text-base font-bold text-[#161719]">接口限流与本地降级监控</h3>
          <el-tag :type="(rateLimits?.redisFallbackCount || 0) > 0 ? 'warning' : 'success'" size="small">
            Redis 降级次数：{{ rateLimits?.redisFallbackCount ?? 0 }}
          </el-tag>
        </div>

        <el-table :data="endpointRows" size="small" border empty-text="暂无限流请求计数">
          <el-table-column prop="endpoint" label="接口方法" min-width="180" />
          <el-table-column prop="allowed" label="放行次数" width="100" align="right" />
          <el-table-column prop="blocked" label="限流拦截" width="100" align="right">
            <template #default="{ row }">
              <el-tag :type="row.blocked > 0 ? 'danger' : 'info'" size="small">{{ row.blocked }}</el-tag>
            </template>
          </el-table-column>
        </el-table>
      </div>

      <!-- Slow SQL Monitor -->
      <div class="rounded-2xl border border-[#eeedf2] bg-white p-5">
        <div class="mb-4 flex flex-wrap items-center justify-between gap-2">
          <h3 class="m-0 text-base font-bold text-[#161719]">MyBatis 慢 SQL 监测</h3>
          <div class="flex gap-2">
            <el-tag size="small" type="info">阈值 {{ slowSqls?.thresholdMs ?? 0 }} ms</el-tag>
            <el-tag size="small" :type="(slowSqls?.slowQueries || 0) > 0 ? 'warning' : 'success'">
              慢查 {{ slowSqls?.slowQueries ?? 0 }} / 总计 {{ slowSqls?.totalQueries ?? 0 }}
            </el-tag>
          </div>
        </div>

        <el-table
          :data="slowSqls?.recent || []"
          size="small"
          border
          max-height="260"
          empty-text="当前无超过阈值的慢 SQL"
        >
          <el-table-column prop="elapsedMs" label="耗时" width="85" align="right">
            <template #default="{ row }">
              <el-tag type="warning" size="small">{{ row.elapsedMs }} ms</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="sql" label="SQL 语句" min-width="240" show-overflow-tooltip />
          <el-table-column label="时间" width="145">
            <template #default="{ row }">{{ formatEventDate(row.capturedAt) }}</template>
          </el-table-column>
        </el-table>
      </div>
    </div>

    <!-- Multi-Currency FX Rates Management -->
    <div class="rounded-2xl border border-[#eeedf2] bg-white p-5">
      <div class="mb-4 flex flex-wrap items-center justify-between gap-3">
        <div>
          <h3 class="m-0 text-base font-bold text-[#161719]">多币种汇率管理 (Frankfurter API)</h3>
          <p class="mt-1 mb-0 text-xs text-[#6f7287]">
            以 USD 为基准账本货币，Redis 缓存 30 分钟；下单时以 BigDecimal HALF_UP 锁定外币结汇快照（外部异常时自动降级数据库兜底）
          </p>
        </div>
        <el-button type="primary" size="small" :icon="Refresh" :loading="syncingFx" @click="handleSyncFx">
          同步实时汇率
        </el-button>
      </div>

      <el-table :data="fxRates" size="small" border empty-text="暂无汇率数据">
        <el-table-column prop="currency" label="目标币种" width="100">
          <template #default="{ row }">
            <span class="font-bold text-[#161719]">{{ row.currency }}</span>
          </template>
        </el-table-column>
        <el-table-column label="兑换汇率 (1 USD)" min-width="150" align="right">
          <template #default="{ row }">
            <span class="font-mono font-semibold">{{ row.rateFromBase }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="minorUnitScale" label="最小单位倍率" width="120" align="right">
          <template #default="{ row }">
            <span>{{ row.minorUnitScale === 1 ? '1 (零小数)' : `${row.minorUnitScale} (2位小数)` }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="source" label="数据来源" width="130">
          <template #default="{ row }">
            <el-tag :type="row.source === 'FRANKFURTER' ? 'success' : 'info'" size="small">
              {{ row.source }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="rateDate" label="牌价日期" width="125" />
        <el-table-column label="最近更新" min-width="160">
          <template #default="{ row }">{{ formatEventDate(row.updatedAt) }}</template>
        </el-table-column>
      </el-table>
    </div>
  </div>
</template>
