<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Plus, Refresh } from '@element-plus/icons-vue'
import { adminApi, eventApi, formatEventDate, formatMoney } from '../../api/client'
import type { EventWithTiers, TicketTier } from '../../types'

const loading = ref(false)
const events = ref<EventWithTiers[]>([])

const createVisible = ref(false)
const creating = ref(false)
const newEvent = reactive({
  externalId: '',
  title: '',
  eventType: 'concert',
  performer: '',
  venueName: '',
  city: 'Guangzhou',
  eventTime: '2026-12-30T20:00:00Z',
  imageUrl: '/posters/poster-indie-live.jpg',
  description: '',
  tierCode: 'GA',
  tierName: 'General Admission',
  priceCents: 4800,
  stock: 80,
  limitPerUser: 2,
})

const posterPresets = [
  { label: '摇滚演唱会现场', value: '/posters/poster-indie-live.jpg' },
  { label: '户外音乐节舞台', value: '/posters/poster-outdoor-fest.jpg' },
  { label: '爵士俱乐部现场', value: '/posters/poster-jazz-club.jpg' },
  { label: '舞台剧 / 演出', value: '/posters/poster-comedy-theater.jpg' },
  { label: '科技 / 架构峰会', value: '/posters/poster-tech-conf.jpg' },
  { label: '现代美术馆展览', value: '/posters/poster-art-fair.jpg' },
]

const tierDialogVisible = ref(false)
const updatingTier = ref(false)
const editingTier = reactive({
  id: 0,
  tierName: '',
  priceCents: 0,
  stock: 0,
  limitPerUser: 2,
})

async function loadEvents() {
  loading.value = true
  try {
    events.value = await eventApi.list()
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '加载活动失败')
  } finally {
    loading.value = false
  }
}

function openEditTier(tier: TicketTier) {
  editingTier.id = tier.id
  editingTier.tierName = tier.tierName
  editingTier.priceCents = tier.priceCents
  editingTier.stock = tier.stock
  editingTier.limitPerUser = tier.limitPerUser
  tierDialogVisible.value = true
}

async function saveTier() {
  updatingTier.value = true
  try {
    await adminApi.updateTier(editingTier.id, {
      priceCents: editingTier.priceCents,
      stock: editingTier.stock,
      limitPerUser: editingTier.limitPerUser,
    })
    ElMessage.success('票档配置已更新')
    tierDialogVisible.value = false
    await loadEvents()
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '更新失败')
  } finally {
    updatingTier.value = false
  }
}

async function submitCreateEvent() {
  if (!newEvent.title.trim()) {
    ElMessage.warning('请填写活动标题')
    return
  }
  creating.value = true
  try {
    await adminApi.createEvent({
      externalId: newEvent.externalId.trim(),
      title: newEvent.title.trim(),
      eventType: newEvent.eventType,
      performer: newEvent.performer.trim() || 'Special Guest',
      venueName: newEvent.venueName.trim() || 'Main Stage',
      city: newEvent.city.trim() || 'Guangzhou',
      eventTime: newEvent.eventTime,
      sourceUrl: '',
      accentColor: '#161719',
      imageUrl: newEvent.imageUrl.trim(),
      description: newEvent.description.trim(),
      tiers: [
        {
          tierCode: newEvent.tierCode.trim().toUpperCase() || 'GA',
          tierName: newEvent.tierName.trim() || 'General Admission',
          priceCents: newEvent.priceCents,
          stock: newEvent.stock,
          limitPerUser: newEvent.limitPerUser,
        },
      ],
    })
    ElMessage.success('活动创建成功')
    createVisible.value = false
    newEvent.externalId = ''
    newEvent.title = ''
    newEvent.description = ''
    await loadEvents()
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '创建失败')
  } finally {
    creating.value = false
  }
}

onMounted(loadEvents)
</script>

<template>
  <div class="space-y-5">
    <div class="flex flex-wrap items-center justify-between gap-3">
      <div>
        <h2 class="m-0 text-xl font-bold text-[#161719]">活动场次与票档库存</h2>
        <p class="mt-1 mb-0 text-xs text-[#6f7287]">支持直接创建新演出，或展开任意活动实时调价、补库存与限购数</p>
      </div>
      <div class="flex gap-2">
        <el-button :icon="Refresh" :loading="loading" @click="loadEvents">刷新</el-button>
        <el-button type="primary" :icon="Plus" @click="createVisible = true">发布新活动</el-button>
      </div>
    </div>

    <div class="rounded-2xl border border-[#eeedf2] bg-white p-4">
      <el-table :data="events" v-loading="loading" row-key="event.id" border>
        <el-table-column type="expand">
          <template #default="{ row }">
            <div class="bg-[#faf9f6] p-4">
              <p class="mb-2 mt-0 text-xs font-bold text-[#585163]">票档明细（支持单档调库存 / 调价）</p>
              <el-table :data="row.tiers" size="small" border>
                <el-table-column prop="id" label="ID" width="70" />
                <el-table-column prop="tierCode" label="档位编码" width="110" />
                <el-table-column prop="tierName" label="档位名称" min-width="160" />
                <el-table-column label="单价" width="110">
                  <template #default="{ row: t }">{{ formatMoney(t.priceCents) }}</template>
                </el-table-column>
                <el-table-column prop="stock" label="当前余票" width="100" align="right">
                  <template #default="{ row: t }">
                    <el-tag :type="t.stock === 0 ? 'danger' : t.stock <= 15 ? 'warning' : 'success'" size="small">
                      {{ t.stock }}
                    </el-tag>
                  </template>
                </el-table-column>
                <el-table-column prop="limitPerUser" label="每人限购" width="95" align="right" />
                <el-table-column label="操作" width="110" align="center">
                  <template #default="{ row: t }">
                    <el-button link type="primary" size="small" @click="openEditTier(t)">调整库存/价</el-button>
                  </template>
                </el-table-column>
              </el-table>
            </div>
          </template>
        </el-table-column>

        <el-table-column label="封面" width="96">
          <template #default="{ row }">
            <img
              v-if="row.event.imageUrl"
              :src="row.event.imageUrl"
              alt=""
              class="h-10 w-18 rounded object-cover"
            />
            <span v-else class="text-xs text-gray-400">无图</span>
          </template>
        </el-table-column>
        <el-table-column prop="event.title" label="活动标题" min-width="220" show-overflow-tooltip />
        <el-table-column prop="event.eventType" label="类型" width="105">
          <template #default="{ row }">
            <el-tag size="small" effect="plain">{{ row.event.eventType }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="event.city" label="城市" width="130" />
        <el-table-column label="开演时间" width="165">
          <template #default="{ row }">{{ formatEventDate(row.event.eventTime) }}</template>
        </el-table-column>
        <el-table-column label="档位数" width="85" align="center">
          <template #default="{ row }">{{ row.tiers.length }}</template>
        </el-table-column>
      </el-table>
    </div>

    <!-- Create Event Dialog -->
    <el-dialog v-model="createVisible" title="发布新活动" width="560px">
      <el-form label-position="top" class="grid gap-x-4 sm:grid-cols-2">
        <el-form-item label="活动标题 *" class="sm:col-span-2">
          <el-input v-model="newEvent.title" placeholder="例如：Winter Indie Acoustic Night" />
        </el-form-item>
        <el-form-item label="外部编号 externalId（留空自动生成）">
          <el-input v-model="newEvent.externalId" placeholder="evt-custom-001" />
        </el-form-item>
        <el-form-item label="分类">
          <el-select v-model="newEvent.eventType" class="w-full">
            <el-option label="concert" value="concert" />
            <el-option label="festival" value="festival" />
            <el-option label="livehouse" value="livehouse" />
            <el-option label="theater" value="theater" />
            <el-option label="conference" value="conference" />
            <el-option label="exhibition" value="exhibition" />
          </el-select>
        </el-form-item>
        <el-form-item label="艺人 / 主讲方">
          <el-input v-model="newEvent.performer" placeholder="Band / Speaker" />
        </el-form-item>
        <el-form-item label="场馆">
          <el-input v-model="newEvent.venueName" placeholder="VOX Livehouse" />
        </el-form-item>
        <el-form-item label="城市">
          <el-input v-model="newEvent.city" placeholder="Shenzhen" />
        </el-form-item>
        <el-form-item label="开演时间 (ISO-8601)">
          <el-input v-model="newEvent.eventTime" />
        </el-form-item>
        <el-form-item label="封面图路径 / URL" class="sm:col-span-2">
          <el-select v-model="newEvent.imageUrl" allow-create filterable class="w-full">
            <el-option v-for="p in posterPresets" :key="p.value" :label="p.label" :value="p.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="活动描述" class="sm:col-span-2">
          <el-input v-model="newEvent.description" type="textarea" :rows="2" placeholder="演出介绍与入场说明..." />
        </el-form-item>
        <el-form-item label="初始票档编码">
          <el-input v-model="newEvent.tierCode" />
        </el-form-item>
        <el-form-item label="票档名称">
          <el-input v-model="newEvent.tierName" />
        </el-form-item>
        <el-form-item label="单价（美分，如 4800=$48）">
          <el-input-number v-model="newEvent.priceCents" :min="0" :step="100" class="w-full" />
        </el-form-item>
        <el-form-item label="初始库存 / 限购">
          <div class="flex gap-2">
            <el-input-number v-model="newEvent.stock" :min="0" class="w-1/2" />
            <el-input-number v-model="newEvent.limitPerUser" :min="1" class="w-1/2" />
          </div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createVisible = false">取消</el-button>
        <el-button type="primary" :loading="creating" @click="submitCreateEvent">确认发布</el-button>
      </template>
    </el-dialog>

    <!-- Edit Tier Dialog -->
    <el-dialog v-model="tierDialogVisible" :title="`调整票档：${editingTier.tierName}`" width="400px">
      <el-form label-position="top">
        <el-form-item label="价格（分，如 5800 = $58.00）">
          <el-input-number v-model="editingTier.priceCents" :min="0" :step="100" class="w-full" />
        </el-form-item>
        <el-form-item label="余票库存">
          <el-input-number v-model="editingTier.stock" :min="0" class="w-full" />
        </el-form-item>
        <el-form-item label="单人限购">
          <el-input-number v-model="editingTier.limitPerUser" :min="1" class="w-full" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="tierDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="updatingTier" @click="saveTier">保存更改</el-button>
      </template>
    </el-dialog>
  </div>
</template>
