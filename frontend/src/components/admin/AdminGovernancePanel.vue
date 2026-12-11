<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Plus, Refresh, Checked } from '@element-plus/icons-vue'
import { adminApi, formatEventDate, formatMoney, promoApi, ticketApi } from '../../api/client'
import type { AdminAuditLog, PromoCode, Ticket } from '../../types'

const promos = ref<PromoCode[]>([])
const promoVisible = ref(false)
const creatingPromo = ref(false)
const promoForm = reactive({
  code: '',
  discountType: 'FIXED_CENTS',
  discountValue: 1000,
  maxUses: 100,
  expireAt: '2027-01-31T23:59:59Z',
})

const checkInForm = reactive({
  ticketCode: '',
  gateId: 'GATE-A1',
})
const verifying = ref(false)
const verifiedTicket = ref<Ticket | null>(null)
const verifyError = ref('')

const auditLogs = ref<AdminAuditLog[]>([])
const auditTotal = ref(0)
const auditPage = ref(1)
const auditLoading = ref(false)

async function loadPromos() {
  try {
    promos.value = await promoApi.list()
  } catch {
    promos.value = []
  }
}

async function createPromo() {
  if (!promoForm.code.trim()) {
    ElMessage.warning('请输入优惠码')
    return
  }
  creatingPromo.value = true
  try {
    await promoApi.create({
      code: promoForm.code.trim().toUpperCase(),
      discountType: promoForm.discountType,
      discountValue: promoForm.discountValue,
      maxUses: promoForm.maxUses,
      expireAt: promoForm.expireAt,
    })
    ElMessage.success('优惠码已创建')
    promoVisible.value = false
    promoForm.code = ''
    await loadPromos()
    await loadAuditLogs()
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '创建优惠码失败')
  } finally {
    creatingPromo.value = false
  }
}

async function handleVerify() {
  if (!checkInForm.ticketCode.trim()) {
    ElMessage.warning('请输入电子票核销码')
    return
  }
  verifying.value = true
  verifiedTicket.value = null
  verifyError.value = ''
  try {
    verifiedTicket.value = await ticketApi.verify(checkInForm.ticketCode, checkInForm.gateId)
    ElMessage.success('核销通过，允许入场！')
    checkInForm.ticketCode = ''
  } catch (err) {
    verifyError.value = err instanceof Error ? err.message : '核销拒绝'
  } finally {
    verifying.value = false
  }
}

async function loadAuditLogs() {
  auditLoading.value = true
  try {
    const res = await adminApi.auditLogs(auditPage.value, 15)
    auditLogs.value = res.items
    auditTotal.value = res.total
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '加载审计日志失败')
  } finally {
    auditLoading.value = false
  }
}

onMounted(() => {
  loadPromos()
  loadAuditLogs()
})
</script>

<template>
  <div class="space-y-6">
    <div class="grid gap-6 lg:grid-cols-2">
      <!-- Gate Check-In Console -->
      <div class="rounded-2xl border border-[#eeedf2] bg-white p-5">
        <div class="mb-4 flex items-center gap-2">
          <Checked class="h-5 w-5 text-[#d1410c]" />
          <h3 class="m-0 text-base font-bold text-[#161719]">现场闸机核销台（防重复刷票）</h3>
        </div>
        <div class="space-y-3">
          <el-input
            v-model="checkInForm.ticketCode"
            placeholder="输入或粘贴票码，例如 FT-XXXXXX"
            clearable
            @keyup.enter="handleVerify"
          />
          <div class="flex gap-3">
            <el-select v-model="checkInForm.gateId" style="width: 160px">
              <el-option label="GATE-A1 主入口" value="GATE-A1" />
              <el-option label="GATE-B2 侧入口" value="GATE-B2" />
              <el-option label="VIP-LANE 贵宾道" value="VIP-LANE" />
            </el-select>
            <el-button type="primary" :loading="verifying" class="flex-1" @click="handleVerify">
              校验并核销放行
            </el-button>
          </div>

          <el-alert
            v-if="verifiedTicket"
            type="success"
            show-icon
            :closable="false"
            :title="`核销成功：${verifiedTicket.ticketCode}`"
            :description="`订单 #${verifiedTicket.orderId} · 闸机 ${verifiedTicket.gateId} · ${formatEventDate(verifiedTicket.verifiedAt)}`"
          />
          <el-alert
            v-if="verifyError"
            type="error"
            show-icon
            :closable="false"
            title="核销拦截"
            :description="verifyError"
          />
        </div>
      </div>

      <!-- Promo Codes -->
      <div class="rounded-2xl border border-[#eeedf2] bg-white p-5">
        <div class="mb-4 flex items-center justify-between">
          <h3 class="m-0 text-base font-bold text-[#161719]">限时优惠码管理</h3>
          <el-button type="primary" size="small" :icon="Plus" @click="promoVisible = true">新增优惠码</el-button>
        </div>

        <el-table :data="promos" size="small" border max-height="220" empty-text="暂无活动优惠码">
          <el-table-column prop="code" label="优惠码" width="120" />
          <el-table-column label="优惠内容" min-width="110">
            <template #default="{ row }">
              {{ row.discountType === 'PERCENT' ? `${row.discountValue}% OFF` : `减 ${formatMoney(row.discountValue)}` }}
            </template>
          </el-table-column>
          <el-table-column label="已用/上限" width="100" align="center">
            <template #default="{ row }">{{ row.usedCount }} / {{ row.maxUses }}</template>
          </el-table-column>
          <el-table-column label="状态" width="80" align="center">
            <template #default="{ row }">
              <el-tag :type="row.active ? 'success' : 'info'" size="small">
                {{ row.active ? '启用' : '停用' }}
              </el-tag>
            </template>
          </el-table-column>
        </el-table>
      </div>
    </div>

    <!-- Admin Audit Logs -->
    <div class="rounded-2xl border border-[#eeedf2] bg-white p-5">
      <div class="mb-4 flex items-center justify-between">
        <div>
          <h3 class="m-0 text-base font-bold text-[#161719]">管理员操作审计日志</h3>
          <p class="mt-0.5 mb-0 text-xs text-[#6f7287]">通过 @AuditAction + 异步有界线程池无侵入落库，不阻塞主业务链路</p>
        </div>
        <el-button size="small" :icon="Refresh" :loading="auditLoading" @click="loadAuditLogs">刷新</el-button>
      </div>

      <el-table :data="auditLogs" v-loading="auditLoading" size="small" border>
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column prop="operatorName" label="操作人" width="120" />
        <el-table-column prop="action" label="动作" width="185">
          <template #default="{ row }">
            <el-tag size="small" effect="plain">{{ row.action }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="targetType" label="资源类型" width="110" />
        <el-table-column prop="detail" label="详情" min-width="220" show-overflow-tooltip />
        <el-table-column prop="durationMs" label="耗时" width="85" align="right">
          <template #default="{ row }">{{ row.durationMs }} ms</template>
        </el-table-column>
        <el-table-column label="时间" width="160">
          <template #default="{ row }">{{ formatEventDate(row.createdAt) }}</template>
        </el-table-column>
      </el-table>

      <div class="mt-4 flex justify-end">
        <el-pagination
          v-model:current-page="auditPage"
          :page-size="15"
          :total="auditTotal"
          layout="total, prev, pager, next"
          @current-change="loadAuditLogs"
        />
      </div>
    </div>

    <!-- Create Promo Dialog -->
    <el-dialog v-model="promoVisible" title="创建优惠码" width="420px">
      <el-form label-position="top">
        <el-form-item label="优惠码 *">
          <el-input v-model="promoForm.code" placeholder="例如：WELCOME20" />
        </el-form-item>
        <el-form-item label="折扣类型">
          <el-select v-model="promoForm.discountType" class="w-full">
            <el-option label="固定立减 (FIXED_CENTS，单位分)" value="FIXED_CENTS" />
            <el-option label="百分比折扣 (PERCENT，如 15 代表 15% OFF)" value="PERCENT" />
          </el-select>
        </el-form-item>
        <el-form-item label="优惠值">
          <el-input-number v-model="promoForm.discountValue" :min="1" class="w-full" />
        </el-form-item>
        <el-form-item label="最大可用次数">
          <el-input-number v-model="promoForm.maxUses" :min="1" class="w-full" />
        </el-form-item>
        <el-form-item label="过期时间 (ISO-8601)">
          <el-input v-model="promoForm.expireAt" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="promoVisible = false">取消</el-button>
        <el-button type="primary" :loading="creatingPromo" @click="createPromo">创建</el-button>
      </template>
    </el-dialog>
  </div>
</template>
