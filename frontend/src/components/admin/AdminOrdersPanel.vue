<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Download, Search } from '@element-plus/icons-vue'
import { adminApi, formatEventDate, formatMoney, formatOrderPayAmount } from '../../api/client'
import type { Order } from '../../types'

const loading = ref(false)
const exporting = ref(false)
const statusFilter = ref('')
const keyword = ref('')
const page = ref(1)
const pageSize = ref(15)
const total = ref(0)
const orders = ref<Order[]>([])

async function loadOrders() {
  loading.value = true
  try {
    const res = await adminApi.orders({
      status: statusFilter.value || undefined,
      keyword: keyword.value || undefined,
      page: page.value,
      size: pageSize.value,
    })
    orders.value = res.items
    total.value = res.total
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '加载订单失败')
  } finally {
    loading.value = false
  }
}

function handleSearch() {
  page.value = 1
  loadOrders()
}

async function handleExport() {
  exporting.value = true
  try {
    const blob = await adminApi.exportOrdersCsv(statusFilter.value || undefined)
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = `orders-${statusFilter.value || 'ALL'}.csv`
    a.click()
    URL.revokeObjectURL(url)
    ElMessage.success('游标流式导出 CSV 成功')
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '导出失败')
  } finally {
    exporting.value = false
  }
}

function statusTag(status: string): 'success' | 'warning' | 'danger' | 'info' {
  if (status === 'PAID') return 'success'
  if (status === 'CREATED') return 'warning'
  if (status === 'EXPIRED') return 'danger'
  return 'info'
}

onMounted(loadOrders)
</script>

<template>
  <div class="space-y-5">
    <div class="flex flex-wrap items-center justify-between gap-3">
      <div>
        <h2 class="m-0 text-xl font-bold text-[#161719]">全站订单检索与 CSV 导出</h2>
        <p class="mt-1 mb-0 text-xs text-[#6f7287]">支持按状态、幂等键与支付流水号分页查询，导出接口采用主键游标流式输出防 OOM + 防 Excel 公式注入</p>
      </div>
      <el-button type="primary" :icon="Download" :loading="exporting" @click="handleExport">
        流式导出 CSV 账单
      </el-button>
    </div>

    <div class="rounded-2xl border border-[#eeedf2] bg-white p-5">
      <div class="mb-4 flex flex-wrap items-center gap-3">
        <el-select v-model="statusFilter" placeholder="全部状态" clearable style="width: 150px" @change="handleSearch">
          <el-option label="待支付 CREATED" value="CREATED" />
          <el-option label="已支付 PAID" value="PAID" />
          <el-option label="已取消 CANCELLED" value="CANCELLED" />
          <el-option label="已过期 EXPIRED" value="EXPIRED" />
        </el-select>
        <el-input
          v-model="keyword"
          placeholder="搜索支付流水号或幂等键..."
          clearable
          style="width: 260px"
          @keyup.enter="handleSearch"
        />
        <el-button type="primary" plain :icon="Search" @click="handleSearch">筛选</el-button>
      </div>

      <el-table :data="orders" v-loading="loading" border>
        <el-table-column prop="id" label="订单 ID" width="85" />
        <el-table-column prop="userId" label="用户 ID" width="85" />
        <el-table-column prop="tierId" label="票档 ID" width="85" />
        <el-table-column prop="quantity" label="数量" width="70" align="right" />
        <el-table-column label="结汇实付" width="150" align="right">
          <template #default="{ row }">
            <div class="leading-tight">
              <div class="font-semibold text-[#161719]">{{ formatOrderPayAmount(row) }}</div>
              <div v-if="row.currency && row.currency !== 'USD'" class="text-[11px] text-[#6f7287]">
                {{ row.currency }} @ {{ row.fxRate }}
              </div>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="USD 基准" width="105" align="right">
          <template #default="{ row }">{{ formatMoney(row.totalCents) }}</template>
        </el-table-column>
        <el-table-column label="优惠" width="85" align="right">
          <template #default="{ row }">{{ formatMoney(row.discountCents || 0) }}</template>
        </el-table-column>
        <el-table-column label="状态" width="115">
          <template #default="{ row }">
            <el-tag :type="statusTag(row.status)" size="small">{{ row.status }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="paymentNo" label="支付流水号" min-width="175" show-overflow-tooltip />
        <el-table-column label="下单时间" width="160">
          <template #default="{ row }">{{ formatEventDate(row.createdAt) }}</template>
        </el-table-column>
      </el-table>

      <div class="mt-4 flex justify-end">
        <el-pagination
          v-model:current-page="page"
          :page-size="pageSize"
          :total="total"
          layout="total, prev, pager, next"
          @current-change="loadOrders"
        />
      </div>
    </div>
  </div>
</template>
