<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import type { UploadRequestOptions } from 'element-plus'
import { Download, Refresh, UploadFilled } from '@element-plus/icons-vue'
import { adminApi, formatEventDate } from '../../api/client'
import type { ImportBatch, ImportRowError } from '../../types'

const loading = ref(false)
const batches = ref<ImportBatch[]>([])
const total = ref(0)
const page = ref(1)
const pageSize = ref(10)

const errorDrawerVisible = ref(false)
const activeBatch = ref<ImportBatch | null>(null)
const errorStatusFilter = ref<string>('')
const errors = ref<ImportRowError[]>([])
const loadingErrors = ref(false)

const retryDialogVisible = ref(false)
const retrying = ref(false)
const activeErrorId = ref<number | null>(null)
const retryForm = reactive({
  externalId: '',
  title: '',
  eventType: 'concert',
  performer: '',
  venueName: '',
  city: '',
  eventTime: '2026-12-25T20:00:00Z',
  tierCode: 'STD',
  tierName: 'Standard',
  priceCents: 2800,
  stock: 50,
  limitPerUser: 2,
  imageUrl: '/posters/poster-indie-live.jpg',
  description: '',
})

async function loadBatches() {
  loading.value = true
  try {
    const res = await adminApi.listImports(page.value, pageSize.value)
    batches.value = res.items
    total.value = res.total
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '加载导入批次失败')
  } finally {
    loading.value = false
  }
}

async function handleCustomUpload(opts: UploadRequestOptions) {
  try {
    const batch = await adminApi.uploadEventsCsv(opts.file)
    ElMessage.success(
      `导入完成：成功 ${batch.successRows}，去重 ${batch.duplicateRows}，错行 ${batch.errorRows}`
    )
    page.value = 1
    await loadBatches()
    if (batch.errorRows > 0) {
      await openErrors(batch)
    }
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '上传导入失败')
  }
}

function downloadTemplateCsv() {
  const sample =
    '\uFEFFexternalId,title,eventType,performer,venueName,city,eventTime,tierCode,tierName,priceCents,stock,limitPerUser,imageUrl,description\n' +
    'demo-upload-01,Harbor Indie Night,livehouse,Neon Waves,VOX Hall,Shenzhen,2026-12-28T20:00:00Z,GA,Standing,2800,100,4,/posters/poster-indie-live.jpg,"Live indie rock showcase"\n' +
    'demo-upload-bad,Bad Price Row Demo,concert,Test Artist,Arena,Guangzhou,2026-12-29T20:00:00Z,VIP,VIP Seat,-100,20,2,/posters/poster-jazz-club.jpg,"Intentionally invalid negative price to demo error isolation"\n'
  const blob = new Blob([sample], { type: 'text/csv;charset=utf-8;' })
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = 'flashtrade-import-template.csv'
  a.click()
  URL.revokeObjectURL(url)
}

async function openErrors(batch: ImportBatch) {
  activeBatch.value = batch
  errorDrawerVisible.value = true
  await loadErrors()
}

async function loadErrors() {
  if (!activeBatch.value) return
  loadingErrors.value = true
  try {
    errors.value = await adminApi.listImportErrors(
      activeBatch.value.id,
      errorStatusFilter.value || undefined
    )
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '加载错行失败')
  } finally {
    loadingErrors.value = false
  }
}

function splitCsvLine(line: string): string[] {
  const cols: string[] = []
  let cur = ''
  let inQuotes = false
  for (let i = 0; i < line.length; i++) {
    const ch = line[i]
    if (ch === '"') {
      if (inQuotes && line[i + 1] === '"') {
        cur += '"'
        i++
      } else {
        inQuotes = !inQuotes
      }
    } else if (ch === ',' && !inQuotes) {
      cols.push(cur.trim())
      cur = ''
    } else {
      cur += ch
    }
  }
  cols.push(cur.trim())
  return cols
}

function openRetryModal(row: ImportRowError) {
  activeErrorId.value = row.id
  const cols = splitCsvLine(row.rawLine || '')
  retryForm.externalId = cols[0] || row.externalId || ''
  retryForm.title = cols[1] || ''
  retryForm.eventType = cols[2] || 'concert'
  retryForm.performer = cols[3] || 'Various Artists'
  retryForm.venueName = cols[4] || 'TBA'
  retryForm.city = cols[5] || 'Guangzhou'
  const parsedTime = cols[6] && !Number.isNaN(Date.parse(cols[6])) ? cols[6] : '2026-12-25T20:00:00Z'
  retryForm.eventTime = parsedTime
  retryForm.tierCode = (cols[7] || 'STD').toUpperCase()
  retryForm.tierName = cols[8] || 'Standard'
  const p = Number(cols[9])
  retryForm.priceCents = Number.isFinite(p) && p >= 0 ? p : 2800
  const s = Number(cols[10])
  retryForm.stock = Number.isFinite(s) && s >= 0 ? s : 50
  const l = Number(cols[11])
  retryForm.limitPerUser = Number.isFinite(l) && l >= 1 ? l : 2
  retryForm.imageUrl = cols[12] || '/posters/poster-indie-live.jpg'
  retryForm.description = cols[13] || ''
  retryDialogVisible.value = true
}

async function submitRetry() {
  if (!activeErrorId.value) return
  retrying.value = true
  try {
    await adminApi.retryImportError(activeErrorId.value, { ...retryForm })
    ElMessage.success('错行已修复并重新入库，状态更新为 RESOLVED')
    retryDialogVisible.value = false
    await Promise.all([loadErrors(), loadBatches()])
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '重试失败')
  } finally {
    retrying.value = false
  }
}

function statusTagType(status: string): 'success' | 'warning' | 'danger' | 'info' {
  if (status === 'COMPLETED') return 'success'
  if (status === 'COMPLETED_WITH_ERRORS') return 'warning'
  if (status === 'FAILED') return 'danger'
  return 'info'
}

onMounted(loadBatches)
</script>

<template>
  <div class="space-y-6">
    <div class="flex flex-wrap items-center justify-between gap-3">
      <div>
        <h2 class="m-0 text-xl font-bold text-[#161719]">CSV 批量导入与错行恢复台</h2>
        <p class="mt-1 mb-0 text-xs text-[#6f7287]">
          逐行流式解析防 OOM · 双重去重（同文件 + 数据库）· 坏数据行隔离入表支持单条修改重放
        </p>
      </div>
      <div class="flex gap-2">
        <el-button :icon="Download" plain @click="downloadTemplateCsv">下载含坏行演示模板 CSV</el-button>
        <el-button :icon="Refresh" :loading="loading" @click="loadBatches">刷新批次</el-button>
      </div>
    </div>

    <div class="rounded-2xl border border-[#eeedf2] bg-white p-5">
      <el-upload
        drag
        accept=".csv"
        :show-file-list="false"
        :http-request="handleCustomUpload"
      >
        <el-icon class="el-icon--upload"><UploadFilled /></el-icon>
        <div class="el-upload__text">
          将演出 CSV 表格拖拽到此处，或 <em>点击选择文件上传</em>
        </div>
        <template #tip>
          <div class="el-upload__tip">
            支持 12 栏或 14 栏（含 imageUrl、description）UTF-8 CSV，合法行直接生效，格式错误行将隔离至下方错误台。
          </div>
        </template>
      </el-upload>
    </div>

    <div class="rounded-2xl border border-[#eeedf2] bg-white p-5">
      <h3 class="mt-0 mb-4 text-base font-bold text-[#161719]">历史导入批次</h3>
      <el-table :data="batches" v-loading="loading" border>
        <el-table-column prop="id" label="批次 ID" width="85" />
        <el-table-column prop="fileName" label="文件名" min-width="200" show-overflow-tooltip />
        <el-table-column prop="totalRows" label="总行数" width="80" align="right" />
        <el-table-column prop="successRows" label="成功" width="80" align="right">
          <template #default="{ row }">
            <span class="font-semibold text-emerald-700">{{ row.successRows }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="duplicateRows" label="去重跳过" width="90" align="right" />
        <el-table-column prop="errorRows" label="待修错行" width="90" align="right">
          <template #default="{ row }">
            <span :class="row.errorRows > 0 ? 'font-bold text-[#d1410c]' : 'text-gray-400'">
              {{ row.errorRows }}
            </span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="185">
          <template #default="{ row }">
            <el-tag :type="statusTagType(row.status)" size="small">{{ row.status }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="导入时间" width="165">
          <template #default="{ row }">{{ formatEventDate(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="120" align="center" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openErrors(row)">
              查看错行
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="mt-4 flex justify-end">
        <el-pagination
          v-model:current-page="page"
          :page-size="pageSize"
          :total="total"
          layout="total, prev, pager, next"
          @current-change="loadBatches"
        />
      </div>
    </div>

    <!-- Error Rows Drawer -->
    <el-drawer
      v-model="errorDrawerVisible"
      :title="`批次 #${activeBatch?.id ?? ''} 错误行隔离台 (${activeBatch?.fileName ?? ''})`"
      size="68%"
    >
      <div class="mb-4 flex items-center justify-between">
        <el-radio-group v-model="errorStatusFilter" size="small" @change="loadErrors">
          <el-radio-button value="">全部</el-radio-button>
          <el-radio-button value="PENDING">待修复 PENDING</el-radio-button>
          <el-radio-button value="RESOLVED">已修复 RESOLVED</el-radio-button>
        </el-radio-group>
        <el-button size="small" :icon="Refresh" @click="loadErrors">刷新</el-button>
      </div>

      <el-table :data="errors" v-loading="loadingErrors" border empty-text="本批次无隔离错误行">
        <el-table-column prop="rowNum" label="行号" width="70" align="center" />
        <el-table-column prop="externalId" label="externalId" width="150" show-overflow-tooltip />
        <el-table-column prop="errorMessage" label="错误原因" min-width="210" />
        <el-table-column prop="rawLine" label="原始 CSV 行" min-width="220" show-overflow-tooltip />
        <el-table-column label="状态" width="105">
          <template #default="{ row }">
            <el-tag :type="row.status === 'RESOLVED' ? 'success' : 'danger'" size="small">
              {{ row.status }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="110" align="center">
          <template #default="{ row }">
            <el-button
              v-if="row.status === 'PENDING'"
              type="primary"
              size="small"
              @click="openRetryModal(row)"
            >
              修正重试
            </el-button>
            <span v-else class="text-xs text-gray-400">已恢复</span>
          </template>
        </el-table-column>
      </el-table>
    </el-drawer>

    <!-- Retry Row Form Dialog -->
    <el-dialog v-model="retryDialogVisible" title="修正错误行并重新入库" width="560px">
      <el-form label-position="top" class="grid gap-x-4 sm:grid-cols-2">
        <el-form-item label="externalId *">
          <el-input v-model="retryForm.externalId" />
        </el-form-item>
        <el-form-item label="活动标题 *">
          <el-input v-model="retryForm.title" />
        </el-form-item>
        <el-form-item label="分类">
          <el-input v-model="retryForm.eventType" />
        </el-form-item>
        <el-form-item label="艺人">
          <el-input v-model="retryForm.performer" />
        </el-form-item>
        <el-form-item label="场馆">
          <el-input v-model="retryForm.venueName" />
        </el-form-item>
        <el-form-item label="城市">
          <el-input v-model="retryForm.city" />
        </el-form-item>
        <el-form-item label="开演时间 (ISO-8601) *" class="sm:col-span-2">
          <el-input v-model="retryForm.eventTime" />
        </el-form-item>
        <el-form-item label="票档编码 *">
          <el-input v-model="retryForm.tierCode" />
        </el-form-item>
        <el-form-item label="票档名称">
          <el-input v-model="retryForm.tierName" />
        </el-form-item>
        <el-form-item label="价格（分，>= 0）*">
          <el-input-number v-model="retryForm.priceCents" :min="0" :step="100" class="w-full" />
        </el-form-item>
        <el-form-item label="库存 / 单人限购">
          <div class="flex gap-2">
            <el-input-number v-model="retryForm.stock" :min="0" class="w-1/2" />
            <el-input-number v-model="retryForm.limitPerUser" :min="1" class="w-1/2" />
          </div>
        </el-form-item>
        <el-form-item label="封面图 URL" class="sm:col-span-2">
          <el-input v-model="retryForm.imageUrl" />
        </el-form-item>
        <el-form-item label="活动描述" class="sm:col-span-2">
          <el-input v-model="retryForm.description" type="textarea" :rows="2" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="retryDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="retrying" @click="submitRetry">提交修正并重放</el-button>
      </template>
    </el-dialog>
  </div>
</template>
