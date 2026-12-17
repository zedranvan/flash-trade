<script setup lang="ts">
import { computed, ref } from 'vue'
import { Location, TopRight } from '@element-plus/icons-vue'
import { useI18n } from '../stores/i18n'

const props = defineProps<{
  venueName: string | null | undefined
  city: string | null | undefined
}>()

const { locale } = useI18n()
const isZh = computed(() => locale.value === 'zh')
const expanded = ref(true)

const CITY_COORDS: Array<{ match: string; lat: number; lon: number }> = [
  { match: 'shenzhen', lat: 22.5431, lon: 114.0579 },
  { match: 'guangzhou', lat: 23.1291, lon: 113.2644 },
  { match: 'hong kong', lat: 22.2855, lon: 114.1577 },
  { match: 'shanghai', lat: 31.2304, lon: 121.4737 },
  { match: 'beijing', lat: 39.9042, lon: 116.4074 },
  { match: 'singapore', lat: 1.2834, lon: 103.8607 },
  { match: 'tokyo', lat: 35.6595, lon: 139.7004 },
  { match: 'new york', lat: 40.7128, lon: -74.006 },
  { match: 'brooklyn', lat: 40.7081, lon: -73.9571 },
  { match: 'miami', lat: 25.7617, lon: -80.1918 },
  { match: 'los angeles', lat: 34.0522, lon: -118.2437 },
  { match: 'london', lat: 51.5072, lon: -0.1276 },
  { match: 'san francisco', lat: 37.7749, lon: -122.4194 },
]

const coords = computed(() => {
  const haystack = `${props.venueName || ''} ${props.city || ''}`.toLowerCase()
  const hit = CITY_COORDS.find((c) => haystack.includes(c.match))
  return hit ?? { lat: 22.5431, lon: 114.0579 }
})

const osmEmbedUrl = computed(() => {
  const { lat, lon } = coords.value
  const delta = 0.025
  const bbox = `${(lon - delta).toFixed(4)},${(lat - delta).toFixed(4)},${(lon + delta).toFixed(4)},${(lat + delta).toFixed(4)}`
  return `https://www.openstreetmap.org/export/embed.html?bbox=${bbox}&layer=mapnik&marker=${lat.toFixed(4)},${lon.toFixed(4)}`
})

const googleMapsUrl = computed(() => {
  const query = [props.venueName, props.city].filter(Boolean).join(', ')
  return `https://www.google.com/maps/search/?api=1&query=${encodeURIComponent(query || 'Live Venue')}`
})
</script>

<template>
  <div class="mt-4">
    <div class="flex flex-wrap items-center justify-between gap-2">
      <button
        type="button"
        class="inline-flex cursor-pointer items-center gap-1.5 rounded-full border border-[#dbdae3] bg-white px-3.5 py-1.5 text-[12px] font-bold text-[#3659e3] transition hover:bg-[#f5f6ff]"
        @click="expanded = !expanded"
      >
        <Location class="h-3.5 w-3.5" />
        <span>
          {{
            expanded
              ? isZh ? '收起场地地图' : 'Hide map'
              : isZh ? '查看场地地图' : 'Show map'
          }}
        </span>
      </button>

      <a
        :href="googleMapsUrl"
        target="_blank"
        rel="noopener noreferrer"
        class="inline-flex items-center gap-1 text-[12px] font-bold text-[#39364f] no-underline transition hover:text-[#d1410c]"
      >
        <span>{{ isZh ? '在 Google Maps 中导航' : 'Get directions' }}</span>
        <TopRight class="h-3.5 w-3.5" />
      </a>
    </div>

    <div
      v-if="expanded"
      class="mt-3 overflow-hidden rounded-[14px] border border-[#e2ded5] bg-[#f5f5f0]"
    >
      <iframe
        :src="osmEmbedUrl"
        :title="`${venueName || 'Venue'} map`"
        loading="lazy"
        referrerpolicy="no-referrer-when-downgrade"
        class="block h-[230px] w-full border-0"
      />
    </div>
  </div>
</template>
