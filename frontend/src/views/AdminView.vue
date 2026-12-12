<script setup lang="ts">
import { getCurrentInstance, ref } from 'vue'
import {
  DataAnalysis,
  Calendar,
  Upload,
  Tickets,
  Monitor,
  Connection,
} from '@element-plus/icons-vue'
import { registerAdminElementPlus } from '../plugins/element-plus-admin'
import AdminOverviewPanel from '../components/admin/AdminOverviewPanel.vue'
import AdminEventsPanel from '../components/admin/AdminEventsPanel.vue'
import AdminImportPanel from '../components/admin/AdminImportPanel.vue'
import AdminOrdersPanel from '../components/admin/AdminOrdersPanel.vue'
import AdminOutboxPanel from '../components/admin/AdminOutboxPanel.vue'
import AdminGovernancePanel from '../components/admin/AdminGovernancePanel.vue'

const instance = getCurrentInstance()
if (instance) {
  registerAdminElementPlus(instance.appContext.app)
}

type SectionKey = 'overview' | 'events' | 'imports' | 'orders' | 'outbox' | 'governance'
const activeSection = ref<SectionKey>('imports')

const menuItems: Array<{ key: SectionKey; label: string; icon: unknown }> = [
  { key: 'overview', label: '概览与观测', icon: DataAnalysis },
  { key: 'events', label: '活动与库存', icon: Calendar },
  { key: 'imports', label: 'CSV 导入与纠错', icon: Upload },
  { key: 'orders', label: '订单与导出', icon: Tickets },
  { key: 'outbox', label: 'Outbox 与支付回调', icon: Connection },
  { key: 'governance', label: '核销 / 优惠 / 审计', icon: Monitor },
]
</script>

<template>
  <div class="min-h-[calc(100vh-68px)] bg-[var(--eb-bg)]">
    <div class="mx-auto flex max-w-[1440px] flex-col gap-6 px-4 py-6 lg:flex-row lg:px-8">
      <!-- Element Plus Enterprise Sidebar -->
      <aside class="w-full shrink-0 lg:w-60">
        <div class="sticky top-24 overflow-hidden rounded-2xl border border-line bg-white p-3">
          <p class="mb-2 mt-1 px-3 text-[11px] font-bold uppercase tracking-wider text-[#6f7287]">
            Organizer Console
          </p>
          <nav class="flex flex-row gap-1 overflow-x-auto lg:flex-col">
            <button
              v-for="item in menuItems"
              :key="item.key"
              type="button"
              class="flex shrink-0 cursor-pointer items-center gap-2.5 rounded-xl border-0 px-3.5 py-2.5 text-left text-sm font-semibold transition"
              :class="
                activeSection === item.key
                  ? 'bg-[#fff2f1] text-[#d1410c]'
                  : 'bg-transparent text-[#39364f] hover:bg-[#f5f5f0]'
              "
              @click="activeSection = item.key"
            >
              <component :is="item.icon" class="h-4 w-4 shrink-0" />
              <span>{{ item.label }}</span>
            </button>
          </nav>
        </div>
      </aside>

      <!-- Main Workspace -->
      <section class="min-w-0 flex-1">
        <AdminOverviewPanel v-if="activeSection === 'overview'" />
        <AdminEventsPanel v-else-if="activeSection === 'events'" />
        <AdminImportPanel v-else-if="activeSection === 'imports'" />
        <AdminOrdersPanel v-else-if="activeSection === 'orders'" />
        <AdminOutboxPanel v-else-if="activeSection === 'outbox'" />
        <AdminGovernancePanel v-else />
      </section>
    </div>
  </div>
</template>
