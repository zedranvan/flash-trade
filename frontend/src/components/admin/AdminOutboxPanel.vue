<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Promotion, Refresh, VideoPlay } from '@element-plus/icons-vue'
import { formatEventDate, outboxApi } from '../../api/client'
import type { OutboxEvent, PaymentWebhookLog } from '../../types'

const loading = ref(false)
const processing = ref(false)
const simulating = ref(false)
const statusFilter = ref('')
const page = ref(1)
const pageSize = ref(12)
const total = ref(0)
const events = ref<OutboxEvent[]>([])
const webhookLogs = ref<PaymentWebhookLog[]>([])

const simForm = reactive({
  orderId: 1,
  paymentNo: '',
  simulateFail: false,
})

async function loadAll() {
  loading.value = true
  try {
    const [evPage, logs] = await Promise.all([
      outboxApi.listEvents(statusFilter.value || undefined, page.value, pageSize.value),
      outboxApi.listWebhookLogs(20),
    ])
    events.value = evPage.items
    total.value = evPage.total
    webhookLogs.value = logs
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '加载 Outbox 与回调数据失败')
  } finally {
    loading.value = false
  }
}

async function handleProcessNow() {
  processing.value = true
  try {
    const res = await outboxApi.processNow()
    ElMessage.success(`本次轮询成功消费 ${res.processed} 条 Outbox 事件`)
    await loadAll()
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '触发消费失败')
  } finally {
    processing.value = false
  }
}

async function handleRetry(id: number) {
  try {
    await outboxApi.retryEvent(id)
    ElMessage.success(`死信事件 #${id} 已重新放回 PENDING 队列`)
    await loadAll()
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '重试失败')
  }
}

async function handleSimulate() {
  if (!simForm.orderId || simForm.orderId <= 0) {
    ElMessage.warning('请填写有效的订单 ID')
    return
  }
  simulating.value = true
  try {
    const res = await outboxApi.simulateWebhook({
      orderId: Number(simForm.orderId),
      paymentNo: simForm.paymentNo.trim() || undefined,
      simulateFail: simForm.simulateFail,
    })
    ElMessage.success(`[${res.handlingResult}] ${res.message}`)
    simForm.paymentNo = ''
    await loadAll()
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '模拟回调失败')
  } finally {
    simulating.value = false
  }
}

function outboxTag(status: string): 'success' | 'warning' | 'danger' | 'info' {
  if (status === 'PROCESSED') return 'success'
  if (status === 'PENDING') return 'warning'
  if (status === 'DEAD_LETTER') return 'danger'
  return 'info'
}

function webhookTag(result: string): 'success' | 'warning' | 'info' | 'danger' {
  if (result === 'PAID') return 'success'
  if (result === 'LATE_PAYMENT_REFUND') return 'warning'
  if (result === 'IGNORED_DUPLICATE') return 'info'
  return 'danger'
}

onMounted(loadAll)
</script>

<template>
  <div class="space-y-6">
    <div class="flex flex-wrap items-center justify-between gap-3">
      <div>
        <h2 class="m-0 text-xl font-bold text-[#161719]">Outbox 本地消息表与支付 Webhook 回调</h2>
        <p class="mt-1 mb-0 text-xs text-[#6f7287]">
          纯 PostgreSQL 替代外部 MQ：HMAC-SHA256 验签 + 30s 隐性宽限期 + 迟到单自动转原路退款 Outbox + FOR UPDATE SKIP LOCKED 消费
        </p>
      </div>
      <div class="flex gap-2">
        <el-button type="primary" plain :icon="VideoPlay" :loading="processing" @click="handleProcessNow">
          立即消费待发事件
        </el-button>
        <el-button :icon="Refresh" :loading="loading" @click="loadAll">刷新</el-button>
      </div>
    </div>

    <!-- Signed Webhook Live Simulator -->
    <div class="rounded-2xl border border-[#eeedf2] bg-white p-5">
      <div class="mb-3 flex items-center gap-2">
        <Promotion class="h-4 w-4 text-[#d1410c]" />
        <h3 class="m-0 text-base font-bold text-[#161719]">第三方支付签名回调演练（HMAC-SHA256）</h3>
      </div>
      <p class="mt-0 mb-4 text-xs text-[#6f7287]">
        对未支付订单发送回调将入账并生成 <code>ORDER_PAID</code> 事件；对已过期 / 已取消订单发送回调将触发防超卖兜底，生成 <code>LATE_PAYMENT_REFUND</code> 原路退款事件。
      </p>
      <div class="flex flex-wrap items-center gap-3">
        <el-input-number v-model="simForm.orderId" :min="1" controls-position="right" style="width: 150px" />
        <el-input
          v-model="simForm.paymentNo"
          placeholder="可选：指定支付流水号（留空自动生成）"
          clearable
          style="width: 260px"
        />
        <el-checkbox v-model="simForm.simulateFail">模拟下游消费失败（测试指数退避/死信）</el-checkbox>
        <el-button type="primary" :loading="simulating" @click="handleSimulate">发送签名 Webhook</el-button>
      </div>
    </div>

    <!-- Outbox Events Table -->
    <div class="rounded-2xl border border-[#eeedf2] bg-white p-5">
      <div class="mb-4 flex flex-wrap items-center justify-between gap-3">
        <h3 class="m-0 text-base font-bold text-[#161719]">Outbox 异步事件队列</h3>
        <el-select
          v-model="statusFilter"
          placeholder="全部状态"
          clearable
          style="width: 160px"
          @change="page = 1; loadAll()"
        >
          <el-option label="待消费 PENDING" value="PENDING" />
          <el-option label="已完成 PROCESSED" value="PROCESSED" />
          <el-option label="死信 DEAD_LETTER" value="DEAD_LETTER" />
        </el-select>
      </div>

      <el-table :data="events" v-loading="loading" size="small" border empty-text="暂无 Outbox 事件">
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column prop="eventType" label="事件类型" width="185">
          <template #default="{ row }">
            <span class="font-mono text-xs font-bold">{{ row.eventType }}</span>
          </template>
        </el-table-column>
        <el-table-column label="聚合对象" width="110">
          <template #default="{ row }">{{ row.aggregateType }} #{{ row.aggregateId }}</template>
        </el-table-column>
        <el-table-column label="状态" width="120">
          <template #default="{ row }">
            <el-tag :type="outboxTag(row.status)" size="small">{{ row.status }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="重试" width="75" align="center">
          <template #default="{ row }">{{ row.retryCount }}/{{ row.maxRetries }}</template>
        </el-table-column>
        <el-table-column prop="payload" label="JSON 载荷" min-width="200" show-overflow-tooltip />
        <el-table-column prop="lastError" label="最近异常" min-width="150" show-overflow-tooltip />
        <el-table-column label="创建时间" width="145">
          <template #default="{ row }">{{ formatEventDate(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="100" align="center">
          <template #default="{ row }">
            <el-button
              v-if="row.status === 'DEAD_LETTER'"
              type="warning"
              size="small"
              link
              @click="handleRetry(row.id)"
            >
              人工重试
            </el-button>
            <span v-else class="text-xs text-[#6f7287]">—</span>
          </template>
        </el-table-column>
      </el-table>

      <div class="mt-4 flex justify-end">
        <el-pagination
          v-model:current-page="page"
          :page-size="pageSize"
          :total="total"
          layout="total, prev, pager, next"
          @current-change="loadAll"
        />
      </div>
    </div>

    <!-- Webhook Audit Logs -->
    <div class="rounded-2xl border border-[#eeedf2] bg-white p-5">
      <h3 class="m-0 mb-4 text-base font-bold text-[#161719]">最近 20 条支付回调审计日志</h3>
      <el-table :data="webhookLogs" size="small" border empty-text="暂无支付 Webhook 回调记录">
        <el-table-column prop="webhookId" label="Webhook ID" min-width="160" show-overflow-tooltip />
        <el-table-column prop="orderId" label="订单 ID" width="90" />
        <el-table-column prop="paymentNo" label="支付流水号" min-width="150" show-overflow-tooltip />
        <el-table-column label="处理结果" width="175">
          <template #default="{ row }">
            <el-tag :type="webhookTag(row.handlingResult)" size="small">{{ row.handlingResult }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="接收时间" width="155">
          <template #default="{ row }">{{ formatEventDate(row.createdAt) }}</template>
        </el-table-column>
      </el-table>
    </div>
  </div>
</template>
