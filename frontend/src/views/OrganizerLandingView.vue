<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { formatEventDate, formatMoney, formatOrderPayAmount, organizerApi } from '../api/client'
import { useAuthStore } from '../stores/auth'
import { useI18n } from '../stores/i18n'
import BaseBadge from '../components/base/BaseBadge.vue'
import BaseButton from '../components/base/BaseButton.vue'
import BaseCard from '../components/base/BaseCard.vue'
import BaseEmpty from '../components/base/BaseEmpty.vue'
import BaseTabs from '../components/base/BaseTabs.vue'
import type {
  Category,
  Order,
  Organization,
  OrganizerAttendeeRow,
  OrganizerEvent,
  OrganizerEventSummary,
  Venue,
} from '../types'

const router = useRouter()
const auth = useAuthStore()
const { locale } = useI18n()

const isZh = computed(() => locale.value === 'zh')

const loading = ref(false)
const submitting = ref(false)
const categories = ref<Category[]>([])
const organizations = ref<Organization[]>([])
const activeOrgId = ref<number | null>(null)
const venues = ref<Venue[]>([])
const events = ref<OrganizerEvent[]>([])
const activeTab = ref<'events' | 'venues'>('events')

const orgForm = reactive({ name: '', description: '' })
const venueForm = reactive({ name: '', city: 'Shenzhen', address: '', capacity: 300 })
const eventForm = reactive({
  title: '',
  eventType: 'concert',
  performer: '',
  venueId: null as number | null,
  venueName: '',
  city: 'Shenzhen',
  eventTime: new Date(Date.now() + 7 * 86400 * 1000).toISOString().slice(0, 16),
  description: '',
})

const tierTargetEventId = ref<number | null>(null)
const insightsEventId = ref<number | null>(null)
const insightsLoading = ref(false)
const insightsSummary = ref<OrganizerEventSummary | null>(null)
const insightsOrders = ref<Order[]>([])
const insightsAttendees = ref<OrganizerAttendeeRow[]>([])
const tierForm = reactive({
  tierCode: 'GA',
  tierName: 'General Admission',
  priceUsd: 35,
  stock: 80,
  limitPerUser: 4,
})

const workspaceTabs = computed(() => [
  { key: 'events', label: isZh.value ? '活动管理' : 'Events', count: events.value.length },
  { key: 'venues', label: isZh.value ? '场馆库' : 'Venues', count: venues.value.length },
])

async function loadWorkspace() {
  if (!auth.isLoggedIn) return
  loading.value = true
  try {
    const [cats, orgs] = await Promise.all([
      organizerApi.listCategories(),
      organizerApi.listMyOrganizations(),
    ])
    categories.value = cats
    organizations.value = orgs
    if (orgs.length > 0 && (!activeOrgId.value || !orgs.some((o) => o.id === activeOrgId.value))) {
      activeOrgId.value = orgs[0].id
    }
    if (activeOrgId.value) {
      await loadOrgDetails(activeOrgId.value)
    }
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : 'Failed to load organizer workspace')
  } finally {
    loading.value = false
  }
}

async function loadOrgDetails(orgId: number) {
  const [vList, eList] = await Promise.all([
    organizerApi.listVenues(orgId),
    organizerApi.listEvents(orgId),
  ])
  venues.value = vList
  events.value = eList
}

async function handleCreateOrg() {
  if (!orgForm.name.trim()) {
    ElMessage.warning(isZh.value ? '请填写主办方组织名称' : 'Please enter organization name')
    return
  }
  submitting.value = true
  try {
    const created = await organizerApi.createOrganization({
      name: orgForm.name.trim(),
      description: orgForm.description.trim(),
    })
    orgForm.name = ''
    orgForm.description = ''
    organizations.value = [...organizations.value, created]
    activeOrgId.value = created.id
    await loadOrgDetails(created.id)
    ElMessage.success(isZh.value ? '组织创建成功' : 'Organization created')
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : 'Create organization failed')
  } finally {
    submitting.value = false
  }
}

async function handleCreateVenue() {
  if (!activeOrgId.value) return
  if (!venueForm.name.trim() || !venueForm.city.trim()) {
    ElMessage.warning(isZh.value ? '请填写场馆名称和城市' : 'Please enter venue name and city')
    return
  }
  submitting.value = true
  try {
    await organizerApi.createVenue(activeOrgId.value, {
      name: venueForm.name.trim(),
      city: venueForm.city.trim(),
      address: venueForm.address.trim(),
      capacity: venueForm.capacity || null,
    })
    venueForm.name = ''
    venueForm.address = ''
    await loadOrgDetails(activeOrgId.value)
    ElMessage.success(isZh.value ? '场馆已入库' : 'Venue saved')
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : 'Create venue failed')
  } finally {
    submitting.value = false
  }
}

async function handleCreateDraftEvent() {
  if (!activeOrgId.value) return
  if (!eventForm.title.trim()) {
    ElMessage.warning(isZh.value ? '请填写活动标题' : 'Please enter event title')
    return
  }
  submitting.value = true
  try {
    const isoTime = new Date(eventForm.eventTime).toISOString()
    const created = await organizerApi.createDraftEvent(activeOrgId.value, {
      venueId: eventForm.venueId,
      title: eventForm.title.trim(),
      eventType: eventForm.eventType,
      performer: eventForm.performer.trim() || eventForm.title.trim(),
      venueName: eventForm.venueId ? undefined : eventForm.venueName.trim(),
      city: eventForm.venueId ? undefined : eventForm.city.trim(),
      eventTime: isoTime,
      listed: true,
      description: eventForm.description.trim(),
    })
    eventForm.title = ''
    eventForm.performer = ''
    eventForm.description = ''
    tierTargetEventId.value = created.id
    await loadOrgDetails(activeOrgId.value)
    ElMessage.success(isZh.value ? '草稿已创建，请先配票档再发布' : 'Draft created — add a ticket tier before publishing')
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : 'Create draft failed')
  } finally {
    submitting.value = false
  }
}

async function handleAddTier(eventId: number) {
  if (!activeOrgId.value) return
  submitting.value = true
  try {
    await organizerApi.addTier(activeOrgId.value, eventId, {
      tierCode: tierForm.tierCode.trim().toUpperCase(),
      tierName: tierForm.tierName.trim(),
      priceCents: Math.round(Number(tierForm.priceUsd) * 100),
      stock: Number(tierForm.stock),
      limitPerUser: Number(tierForm.limitPerUser),
    })
    tierTargetEventId.value = null
    ElMessage.success(isZh.value ? '票档已添加，现在可以点击发布' : 'Tier added — ready to publish')
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : 'Add tier failed')
  } finally {
    submitting.value = false
  }
}

async function handleTransition(action: 'publish' | 'unpublish' | 'cancel', eventId: number) {
  if (!activeOrgId.value) return
  submitting.value = true
  try {
    if (action === 'publish') {
      await organizerApi.publishEvent(activeOrgId.value, eventId)
      ElMessage.success(isZh.value ? '活动已发布上线（LIVE）' : 'Event is now LIVE')
    } else if (action === 'unpublish') {
      await organizerApi.unpublishEvent(activeOrgId.value, eventId)
      ElMessage.success(isZh.value ? '活动已下架（UNPUBLISHED）' : 'Event unpublished')
    } else {
      await organizerApi.cancelEvent(activeOrgId.value, eventId)
      ElMessage.success(isZh.value ? '活动已取消（CANCELED）' : 'Event canceled')
    }
    await loadOrgDetails(activeOrgId.value)
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : 'Status transition failed')
  } finally {
    submitting.value = false
  }
}

function statusTone(status: OrganizerEvent['status']) {
  if (status === 'LIVE') return 'highlight'
  if (status === 'CANCELED') return 'danger'
  if (status === 'DRAFT') return 'brand'
  return 'neutral'
}

async function toggleInsights(eventId: number) {
  if (!activeOrgId.value) return
  if (insightsEventId.value === eventId) {
    insightsEventId.value = null
    return
  }
  insightsEventId.value = eventId
  insightsLoading.value = true
  try {
    const [summary, ordList, attList] = await Promise.all([
      organizerApi.getEventSummary(activeOrgId.value, eventId),
      organizerApi.listEventOrders(activeOrgId.value, eventId),
      organizerApi.listEventAttendees(activeOrgId.value, eventId),
    ])
    insightsSummary.value = summary
    insightsOrders.value = ordList
    insightsAttendees.value = attList
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : 'Failed to load event insights')
  } finally {
    insightsLoading.value = false
  }
}

watch(activeOrgId, (id) => {
  if (id) loadOrgDetails(id)
})

onMounted(() => {
  if (auth.isLoggedIn) {
    loadWorkspace()
  }
})
</script>

<template>
  <div class="min-h-[calc(100vh-68px)] bg-canvas py-10">
    <div class="eb-container">
      <!-- Logged-out landing view -->
      <section v-if="!auth.isLoggedIn" class="grid items-center gap-10 py-6 lg:grid-cols-12">
        <div class="lg:col-span-6">
          <span class="text-[12px] font-extrabold uppercase tracking-[0.08em] text-brand">
            {{ isZh ? '主办方多租户工作台' : 'ORGANIZER WORKSPACE' }}
          </span>
          <h1 class="mt-3 mb-0 text-[34px] font-extrabold leading-[1.1] tracking-[-0.03em] text-ink sm:text-[48px]">
            {{ isZh ? '创建你的主办方组织，按标准流程发布活动' : 'Launch your organizer workspace and publish live events' }}
          </h1>
          <p class="mt-4 mb-0 max-w-xl text-[15px] leading-relaxed text-ink-2">
            {{
              isZh
                ? '独立管理组织下的场馆库、活动草稿、票档库存与上下架状态机，与其他主办方数据严格隔离。'
                : 'Manage reusable venues, event drafts, ticket tiers, and publish/unpublish/cancel lifecycles in an isolated tenant workspace.'
            }}
          </p>
          <div class="mt-7 flex flex-wrap gap-3">
            <BaseButton size="lg" @click="router.push({ name: 'auth', query: { redirect: '/organizer' } })">
              {{ isZh ? '登录后进入工作台' : 'Sign in to get started' }}
            </BaseButton>
            <BaseButton variant="secondary" size="lg" @click="router.push('/')">
              {{ isZh ? '浏览在售活动' : 'Browse live events' }}
            </BaseButton>
          </div>
        </div>
        <div class="lg:col-span-6">
          <div class="overflow-hidden rounded-[20px] bg-ink shadow-[0_18px_42px_rgba(25,22,19,0.14)]">
            <img
              src="/posters/poster-outdoor-fest.jpg"
              alt="Organizer workspace"
              class="h-[260px] w-full object-cover sm:h-[360px]"
            />
          </div>
        </div>
      </section>

      <!-- Logged-in Multi-Tenant Organizer Workspace -->
      <section v-else class="space-y-6">
        <div class="flex flex-wrap items-end justify-between gap-4">
          <div>
            <p class="m-0 text-[12px] font-extrabold uppercase tracking-[0.08em] text-brand">
              {{ isZh ? '主办方工作台 · 多租户隔离' : 'ORGANIZER WORKSPACE' }}
            </p>
            <h1 class="mt-1 mb-0 text-[28px] font-extrabold tracking-[-0.02em] text-ink sm:text-[34px]">
              {{ isZh ? '组织、场馆与活动发布' : 'Organizations, Venues & Events' }}
            </h1>
          </div>
          <div v-if="organizations.length > 0" class="flex flex-wrap items-center gap-2">
            <button
              v-for="org in organizations"
              :key="org.id"
              type="button"
              class="h-9 cursor-pointer rounded-full border px-4 text-[13px] font-bold transition"
              :class="
                activeOrgId === org.id
                  ? 'border-ink bg-ink text-white'
                  : 'border-line bg-surface text-ink hover:bg-sunken'
              "
              @click="activeOrgId = org.id"
            >
              {{ org.name }}
            </button>
          </div>
        </div>

        <!-- Step 1: Create first organization if none -->
        <BaseCard v-if="!loading && organizations.length === 0">
          <h2 class="m-0 text-[18px] font-extrabold text-ink">
            {{ isZh ? '第一步：创建你的主办方组织' : 'Step 1: Create your first organization' }}
          </h2>
          <p class="mt-1.5 mb-5 text-[13px] text-ink-3">
            {{ isZh ? '活动、场馆和票务数据均归属组织，创建后你自动成为 OWNER。' : 'All venues and events belong to an organization. You become its OWNER automatically.' }}
          </p>
          <div class="grid max-w-xl gap-3">
            <input
              v-model="orgForm.name"
              type="text"
              :placeholder="isZh ? '组织名称，例如：深圳声浪厂牌' : 'Organization name, e.g. Soundwave Live'"
              class="h-11 rounded-[10px] border border-line bg-surface px-3.5 text-[14px] text-ink outline-none focus:border-ink"
            />
            <input
              v-model="orgForm.description"
              type="text"
              :placeholder="isZh ? '简介（可选）' : 'Short description (optional)'"
              class="h-11 rounded-[10px] border border-line bg-surface px-3.5 text-[14px] text-ink outline-none focus:border-ink"
            />
            <div>
              <BaseButton :disabled="submitting" @click="handleCreateOrg">
                {{ isZh ? '创建组织' : 'Create organization' }}
              </BaseButton>
            </div>
          </div>
        </BaseCard>

        <!-- Active Organization Workspace -->
        <template v-else-if="activeOrgId">
          <BaseTabs
            :model-value="activeTab"
            :tabs="workspaceTabs"
            @update:model-value="activeTab = $event as 'events' | 'venues'"
          />

          <!-- Events Tab -->
          <div v-if="activeTab === 'events'" class="grid gap-6 lg:grid-cols-12">
            <!-- Create Draft Event Form -->
            <div class="lg:col-span-5">
              <BaseCard>
                <h2 class="m-0 text-[16px] font-extrabold text-ink">
                  {{ isZh ? '新建活动草稿（DRAFT）' : 'New Draft Event' }}
                </h2>
                <p class="mt-1 mb-4 text-[12px] text-ink-3">
                  {{ isZh ? '新建后处于 DRAFT 状态（不会泄露到首页），配好票档后点「发布」才会对外在售。' : 'Starts as DRAFT (hidden from public). Add at least one tier, then click Publish.' }}
                </p>
                <div class="grid gap-3">
                  <input
                    v-model="eventForm.title"
                    type="text"
                    :placeholder="isZh ? '活动标题 *' : 'Event title *'"
                    class="h-10 rounded-[10px] border border-line bg-surface px-3 text-[13px] text-ink outline-none focus:border-ink"
                  />
                  <div class="grid grid-cols-2 gap-2.5">
                    <select
                      v-model="eventForm.eventType"
                      class="h-10 rounded-[10px] border border-line bg-surface px-3 text-[13px] text-ink outline-none focus:border-ink"
                    >
                      <option v-for="c in categories" :key="c.code" :value="c.code">
                        {{ isZh ? c.nameZh : c.nameEn }}
                      </option>
                    </select>
                    <input
                      v-model="eventForm.performer"
                      type="text"
                      :placeholder="isZh ? '艺人 / 嘉宾' : 'Performer / Host'"
                      class="h-10 rounded-[10px] border border-line bg-surface px-3 text-[13px] text-ink outline-none focus:border-ink"
                    />
                  </div>
                  <select
                    v-model="eventForm.venueId"
                    class="h-10 rounded-[10px] border border-line bg-surface px-3 text-[13px] text-ink outline-none focus:border-ink"
                  >
                    <option :value="null">{{ isZh ? '手动填写场馆（或选下方已建场馆）' : 'Enter venue manually (or pick saved venue)' }}</option>
                    <option v-for="v in venues" :key="v.id" :value="v.id">
                      {{ v.name }} · {{ v.city }}
                    </option>
                  </select>
                  <div v-if="!eventForm.venueId" class="grid grid-cols-2 gap-2.5">
                    <input
                      v-model="eventForm.venueName"
                      type="text"
                      :placeholder="isZh ? '场馆名称 *' : 'Venue name *'"
                      class="h-10 rounded-[10px] border border-line bg-surface px-3 text-[13px] text-ink outline-none focus:border-ink"
                    />
                    <input
                      v-model="eventForm.city"
                      type="text"
                      :placeholder="isZh ? '城市 *' : 'City *'"
                      class="h-10 rounded-[10px] border border-line bg-surface px-3 text-[13px] text-ink outline-none focus:border-ink"
                    />
                  </div>
                  <input
                    v-model="eventForm.eventTime"
                    type="datetime-local"
                    class="h-10 rounded-[10px] border border-line bg-surface px-3 text-[13px] text-ink outline-none focus:border-ink"
                  />
                  <textarea
                    v-model="eventForm.description"
                    rows="2"
                    :placeholder="isZh ? '活动简介（可选）' : 'Description (optional)'"
                    class="rounded-[10px] border border-line bg-surface p-3 text-[13px] text-ink outline-none focus:border-ink"
                  />
                  <BaseButton block :disabled="submitting" @click="handleCreateDraftEvent">
                    {{ isZh ? '保存为草稿' : 'Create draft' }}
                  </BaseButton>
                </div>
              </BaseCard>
            </div>

            <!-- Org Events List -->
            <div class="space-y-4 lg:col-span-7">
              <BaseEmpty
                v-if="!loading && events.length === 0"
                :title="isZh ? '当前组织还没有活动' : 'No events in this organization yet'"
                :description="isZh ? '在左侧创建第一场草稿活动。' : 'Create your first draft event on the left.'"
              />
              <BaseCard v-for="ev in events" :key="ev.id">
                <div class="flex flex-wrap items-start justify-between gap-3">
                  <div>
                    <div class="flex flex-wrap items-center gap-2">
                      <BaseBadge :tone="statusTone(ev.status)">{{ ev.status }}</BaseBadge>
                      <span class="text-[12px] text-ink-3">#{{ ev.id }} · {{ ev.eventType }}</span>
                    </div>
                    <h3 class="mt-2 mb-0 text-[17px] font-extrabold text-ink">{{ ev.title }}</h3>
                    <p class="mt-1 mb-0 text-[13px] text-ink-3">
                      {{ ev.venueName }} · {{ ev.city }} · {{ formatEventDate(ev.eventTime) }}
                    </p>
                  </div>
                  <div class="flex flex-wrap items-center gap-2">
                    <BaseButton
                      v-if="ev.status === 'LIVE'"
                      variant="secondary"
                      size="sm"
                      @click="router.push(`/events/${ev.id}`)"
                    >
                      {{ isZh ? '查看前台' : 'View live' }}
                    </BaseButton>
                    <BaseButton
                      variant="ghost"
                      size="sm"
                      @click="toggleInsights(ev.id)"
                    >
                      {{ isZh ? '数据与账本' : 'Insights' }}
                    </BaseButton>
                    <BaseButton
                      v-if="ev.status !== 'CANCELED' && ev.status !== 'ENDED'"
                      variant="ghost"
                      size="sm"
                      @click="tierTargetEventId = tierTargetEventId === ev.id ? null : ev.id"
                    >
                      {{ isZh ? '+ 配票档' : '+ Add tier' }}
                    </BaseButton>
                    <BaseButton
                      v-if="ev.status === 'DRAFT' || ev.status === 'UNPUBLISHED'"
                      size="sm"
                      :disabled="submitting"
                      @click="handleTransition('publish', ev.id)"
                    >
                      {{ isZh ? '发布上线' : 'Publish' }}
                    </BaseButton>
                    <BaseButton
                      v-if="ev.status === 'LIVE'"
                      variant="secondary"
                      size="sm"
                      :disabled="submitting"
                      @click="handleTransition('unpublish', ev.id)"
                    >
                      {{ isZh ? '下架' : 'Unpublish' }}
                    </BaseButton>
                    <BaseButton
                      v-if="ev.status !== 'CANCELED' && ev.status !== 'ENDED'"
                      variant="danger"
                      size="sm"
                      :disabled="submitting"
                      @click="handleTransition('cancel', ev.id)"
                    >
                      {{ isZh ? '取消' : 'Cancel' }}
                    </BaseButton>
                  </div>
                </div>

                <!-- Inline Tier Editor -->
                <div v-if="tierTargetEventId === ev.id" class="mt-4 rounded-[12px] bg-canvas p-4">
                  <p class="m-0 mb-3 text-[12px] font-bold text-ink">
                    {{ isZh ? '为本场活动添加票档（发布前至少需 1 个库存 > 0 的票档）' : 'Add ticket tier (at least 1 tier with stock > 0 required to publish)' }}
                  </p>
                  <div class="grid gap-2.5 sm:grid-cols-5">
                    <input
                      v-model="tierForm.tierCode"
                      type="text"
                      placeholder="GA / VIP"
                      class="h-9 rounded-[8px] border border-line bg-surface px-2.5 text-[12px]"
                    />
                    <input
                      v-model="tierForm.tierName"
                      type="text"
                      :placeholder="isZh ? '票档名称' : 'Tier name'"
                      class="h-9 rounded-[8px] border border-line bg-surface px-2.5 text-[12px]"
                    />
                    <input
                      v-model.number="tierForm.priceUsd"
                      type="number"
                      min="0"
                      placeholder="USD"
                      class="h-9 rounded-[8px] border border-line bg-surface px-2.5 text-[12px]"
                    />
                    <input
                      v-model.number="tierForm.stock"
                      type="number"
                      min="1"
                      :placeholder="isZh ? '库存' : 'Stock'"
                      class="h-9 rounded-[8px] border border-line bg-surface px-2.5 text-[12px]"
                    />
                    <BaseButton size="sm" :disabled="submitting" @click="handleAddTier(ev.id)">
                      {{ isZh ? '保存票档' : 'Save tier' }}
                    </BaseButton>
                  </div>
                </div>

                <!-- Inline Organizer Insights & Ledger Balance Panel -->
                <div v-if="insightsEventId === ev.id" class="mt-4 rounded-[12px] border border-line bg-canvas p-4">
                  <div v-if="insightsLoading" class="py-4 text-center text-[12px] text-ink-3">
                    {{ isZh ? '加载账本与参会人数据...' : 'Loading ledger & attendees...' }}
                  </div>
                  <template v-else-if="insightsSummary">
                    <div class="grid grid-cols-2 gap-3 sm:grid-cols-4">
                      <div class="rounded-[10px] bg-surface p-3">
                        <p class="m-0 text-[11px] font-bold text-ink-3">{{ isZh ? '已付订单' : 'Paid Orders' }}</p>
                        <p class="mt-1 mb-0 text-[18px] font-extrabold text-ink">{{ insightsSummary.paidOrderCount }}</p>
                      </div>
                      <div class="rounded-[10px] bg-surface p-3">
                        <p class="m-0 text-[11px] font-bold text-ink-3">{{ isZh ? '出票 / 已核销' : 'Issued / Used' }}</p>
                        <p class="mt-1 mb-0 text-[18px] font-extrabold text-ink">
                          {{ insightsSummary.ticketsIssued }} / {{ insightsSummary.ticketsCheckedIn }}
                        </p>
                      </div>
                      <div class="rounded-[10px] bg-surface p-3">
                        <p class="m-0 text-[11px] font-bold text-ink-3">{{ isZh ? '账本收款' : 'Ledger Gross' }}</p>
                        <p class="mt-1 mb-0 text-[18px] font-extrabold text-ink">{{ formatMoney(insightsSummary.grossUsdCents) }}</p>
                      </div>
                      <div class="rounded-[10px] bg-surface p-3">
                        <p class="m-0 text-[11px] font-bold text-ink-3">{{ isZh ? '可结算净额' : 'Net Balance' }}</p>
                        <p class="mt-1 mb-0 text-[18px] font-extrabold text-success">{{ formatMoney(insightsSummary.netUsdCents) }}</p>
                      </div>
                    </div>

                    <div class="mt-4 grid gap-4 md:grid-cols-2">
                      <div>
                        <p class="m-0 mb-2 text-[12px] font-extrabold text-ink">
                          {{ isZh ? `订单列表 (${insightsOrders.length})` : `Orders (${insightsOrders.length})` }}
                        </p>
                        <div v-if="insightsOrders.length === 0" class="text-[12px] text-ink-3">
                          {{ isZh ? '暂无订单' : 'No orders yet' }}
                        </div>
                        <div v-else class="max-h-44 space-y-1.5 overflow-y-auto">
                          <div
                            v-for="ord in insightsOrders"
                            :key="ord.id"
                            class="flex items-center justify-between rounded-[8px] bg-surface px-3 py-2 text-[12px]"
                          >
                            <span class="font-bold text-ink">#{{ ord.id }} · {{ ord.status }}</span>
                            <span class="font-semibold text-ink-2">{{ formatOrderPayAmount(ord) }}</span>
                          </div>
                        </div>
                      </div>
                      <div>
                        <p class="m-0 mb-2 text-[12px] font-extrabold text-ink">
                          {{ isZh ? `参会人名单 (${insightsAttendees.length})` : `Attendees (${insightsAttendees.length})` }}
                        </p>
                        <div v-if="insightsAttendees.length === 0" class="text-[12px] text-ink-3">
                          {{ isZh ? '暂无已出票参会人' : 'No attendees yet' }}
                        </div>
                        <div v-else class="max-h-44 space-y-1.5 overflow-y-auto">
                          <div
                            v-for="att in insightsAttendees"
                            :key="att.ticketId"
                            class="flex items-center justify-between rounded-[8px] bg-surface px-3 py-2 text-[12px]"
                          >
                            <div>
                              <span class="font-bold text-ink">{{ att.buyerName || 'Guest' }}</span>
                              <span class="ml-2 font-mono text-[11px] text-ink-3">{{ att.ticketCode }}</span>
                            </div>
                            <BaseBadge :tone="att.status === 'USED' ? 'highlight' : att.status === 'VOID' ? 'danger' : 'neutral'">
                              {{ att.status }}
                            </BaseBadge>
                          </div>
                        </div>
                      </div>
                    </div>
                  </template>
                </div>
              </BaseCard>
            </div>
          </div>

          <!-- Venues Tab -->
          <div v-else class="grid gap-6 lg:grid-cols-12">
            <div class="lg:col-span-5">
              <BaseCard>
                <h2 class="m-0 text-[16px] font-extrabold text-ink">
                  {{ isZh ? '新增可复用场馆' : 'Add Reusable Venue' }}
                </h2>
                <div class="mt-4 grid gap-3">
                  <input
                    v-model="venueForm.name"
                    type="text"
                    :placeholder="isZh ? '场馆名称 *' : 'Venue name *'"
                    class="h-10 rounded-[10px] border border-line bg-surface px-3 text-[13px]"
                  />
                  <input
                    v-model="venueForm.city"
                    type="text"
                    :placeholder="isZh ? '城市 *' : 'City *'"
                    class="h-10 rounded-[10px] border border-line bg-surface px-3 text-[13px]"
                  />
                  <input
                    v-model="venueForm.address"
                    type="text"
                    :placeholder="isZh ? '详细地址（可选）' : 'Address (optional)'"
                    class="h-10 rounded-[10px] border border-line bg-surface px-3 text-[13px]"
                  />
                  <input
                    v-model.number="venueForm.capacity"
                    type="number"
                    min="1"
                    :placeholder="isZh ? '容纳人数' : 'Capacity'"
                    class="h-10 rounded-[10px] border border-line bg-surface px-3 text-[13px]"
                  />
                  <BaseButton block :disabled="submitting" @click="handleCreateVenue">
                    {{ isZh ? '保存场馆' : 'Save venue' }}
                  </BaseButton>
                </div>
              </BaseCard>
            </div>
            <div class="space-y-3 lg:col-span-7">
              <BaseEmpty
                v-if="!loading && venues.length === 0"
                :title="isZh ? '暂无已建档场馆' : 'No venues saved yet'"
                :description="isZh ? '建好的场馆可在多场活动中直接复用。' : 'Saved venues can be reused across multiple events.'"
              />
              <BaseCard v-for="v in venues" :key="v.id">
                <div class="flex items-center justify-between gap-3">
                  <div>
                    <h3 class="m-0 text-[15px] font-extrabold text-ink">{{ v.name }}</h3>
                    <p class="mt-1 mb-0 text-[13px] text-ink-3">
                      {{ v.city }}<template v-if="v.address"> · {{ v.address }}</template>
                    </p>
                  </div>
                  <BaseBadge v-if="v.capacity">{{ v.capacity }} {{ isZh ? '人' : 'cap' }}</BaseBadge>
                </div>
              </BaseCard>
            </div>
          </div>
        </template>
      </section>
    </div>
  </div>
</template>
