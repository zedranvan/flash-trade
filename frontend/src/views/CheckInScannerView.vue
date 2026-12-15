<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Camera, CircleCheckFilled, CircleCloseFilled, Upload } from '@element-plus/icons-vue'
import { ticketApi } from '../api/client'
import { useAuthStore } from '../stores/auth'
import { useI18n } from '../stores/i18n'
import BaseBadge from '../components/base/BaseBadge.vue'
import BaseButton from '../components/base/BaseButton.vue'
import BaseCard from '../components/base/BaseCard.vue'
import type { Ticket } from '../types'

interface ScanRecord {
  id: number
  code: string
  gateId: string
  ok: boolean
  message: string
  time: string
  ticket?: Ticket
}

interface BarcodeDetectorLike {
  detect(source: ImageBitmapSource): Promise<Array<{ rawValue?: string }>>
}

const router = useRouter()
const auth = useAuthStore()
const { locale } = useI18n()
const isZh = computed(() => locale.value === 'zh')

const gateId = ref('GATE-A1')
const manualCode = ref('')
const verifying = ref(false)
const cameraActive = ref(false)
const cameraSupported = ref(false)
const barcodeSupported = ref(false)
const videoRef = ref<HTMLVideoElement | null>(null)
const codeInputRef = ref<HTMLInputElement | null>(null)

const lastResult = ref<ScanRecord | null>(null)
const scanHistory = ref<ScanRecord[]>([])

let mediaStream: MediaStream | null = null
let scanRaf = 0
let detector: BarcodeDetectorLike | null = null
let lastAutoCode = ''
let lastAutoAt = 0
let seq = 1

const passCount = computed(() => scanHistory.value.filter((r) => r.ok).length)
const rejectCount = computed(() => scanHistory.value.filter((r) => !r.ok).length)

function formatNow(): string {
  return new Date().toLocaleTimeString('en-US', { hour12: false })
}

async function verifyCode(raw: string) {
  const code = raw.trim().toUpperCase()
  if (!code || verifying.value) return
  verifying.value = true
  try {
    const ticket = await ticketApi.verify(code, gateId.value.trim() || 'GATE-A1')
    const rec: ScanRecord = {
      id: seq++,
      code: ticket.ticketCode,
      gateId: ticket.gateId || gateId.value,
      ok: true,
      message: isZh.value ? '核销通过 · 允许入场' : 'VALID TICKET · ADMITTED',
      time: formatNow(),
      ticket,
    }
    lastResult.value = rec
    scanHistory.value = [rec, ...scanHistory.value].slice(0, 30)
    manualCode.value = ''
  } catch (err) {
    const msg = err instanceof Error ? err.message : 'Check-in rejected'
    const rec: ScanRecord = {
      id: seq++,
      code,
      gateId: gateId.value,
      ok: false,
      message: msg,
      time: formatNow(),
    }
    lastResult.value = rec
    scanHistory.value = [rec, ...scanHistory.value].slice(0, 30)
  } finally {
    verifying.value = false
    codeInputRef.value?.focus()
  }
}

async function startCamera() {
  if (!navigator.mediaDevices?.getUserMedia) {
    ElMessage.warning(isZh.value ? '当前浏览器不支持调起摄像头' : 'Camera API is not supported in this browser')
    return
  }
  try {
    mediaStream = await navigator.mediaDevices.getUserMedia({
      video: { facingMode: { ideal: 'environment' } },
      audio: false,
    })
    cameraActive.value = true
    requestAnimationFrame(() => {
      if (videoRef.value && mediaStream) {
        videoRef.value.srcObject = mediaStream
        videoRef.value.play().catch(() => {})
        if (detector) {
          scanLoop()
        }
      }
    })
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : 'Failed to open camera')
  }
}

function stopCamera() {
  if (scanRaf) {
    cancelAnimationFrame(scanRaf)
    scanRaf = 0
  }
  if (mediaStream) {
    mediaStream.getTracks().forEach((t) => t.stop())
    mediaStream = null
  }
  cameraActive.value = false
}

async function scanLoop() {
  if (!cameraActive.value || !videoRef.value || !detector) return
  if (videoRef.value.readyState >= 2 && !verifying.value) {
    try {
      const codes = await detector.detect(videoRef.value)
      const hit = codes.find((c) => c.rawValue && c.rawValue.trim().length > 0)?.rawValue?.trim()
      if (hit) {
        const now = Date.now()
        if (hit !== lastAutoCode || now - lastAutoAt > 3500) {
          lastAutoCode = hit
          lastAutoAt = now
          await verifyCode(hit)
        }
      }
    } catch {
      // Ignore single-frame decode errors
    }
  }
  scanRaf = requestAnimationFrame(scanLoop)
}

async function handleImageUpload(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) return
  if (!detector) {
    ElMessage.warning(
      isZh.value
        ? '当前浏览器未启用原生 QR 解码器，请直接输入票码核销'
        : 'Native QR decoder unavailable in this browser; please enter ticket code manually'
    )
    return
  }
  try {
    const bitmap = await createImageBitmap(file)
    const codes = await detector.detect(bitmap)
    bitmap.close()
    const raw = codes.find((c) => c.rawValue)?.rawValue?.trim()
    if (!raw) {
      ElMessage.warning(isZh.value ? '未在图片中识别到有效二维码' : 'No QR code detected in image')
      return
    }
    await verifyCode(raw)
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : 'Failed to decode QR image')
  }
}

onMounted(() => {
  if (!auth.isLoggedIn) {
    router.replace('/auth?redirect=/checkin')
    return
  }
  cameraSupported.value = Boolean(navigator.mediaDevices?.getUserMedia)
  const BD = (window as unknown as { BarcodeDetector?: new (opts: { formats: string[] }) => BarcodeDetectorLike }).BarcodeDetector
  if (BD) {
    try {
      detector = new BD({ formats: ['qr_code'] })
      barcodeSupported.value = true
    } catch {
      detector = null
    }
  }
  codeInputRef.value?.focus()
})

onUnmounted(() => {
  stopCamera()
})
</script>

<template>
  <div class="min-h-[calc(100vh-68px)] bg-canvas py-10">
    <div class="eb-container max-w-[960px]">
      <!-- Header -->
      <div class="mb-6 flex flex-wrap items-end justify-between gap-4">
        <div>
          <p class="m-0 text-[12px] font-extrabold uppercase tracking-[0.08em] text-brand">
            {{ isZh ? '现场闸机核销台' : 'GATE CHECK-IN SCANNER' }}
          </p>
          <h1 class="mt-1 mb-0 text-[28px] font-extrabold tracking-[-0.02em] text-ink">
            {{ isZh ? '二维码扫码 / 票码实时核销' : 'Live QR & Ticket Verification' }}
          </h1>
        </div>
        <div class="flex items-center gap-2">
          <BaseBadge tone="highlight">
            {{ isZh ? `已放行 ${passCount}` : `Admitted ${passCount}` }}
          </BaseBadge>
          <BaseBadge tone="danger">
            {{ isZh ? `已拦截 ${rejectCount}` : `Rejected ${rejectCount}` }}
          </BaseBadge>
        </div>
      </div>

      <!-- Instant Green/Red Gate Verdict Banner -->
      <div
        v-if="lastResult"
        class="mb-6 flex items-center gap-4 rounded-[16px] border p-5 transition"
        :class="
          lastResult.ok
            ? 'border-emerald-300 bg-emerald-50 text-emerald-950'
            : 'border-rose-300 bg-rose-50 text-rose-950'
        "
      >
        <CircleCheckFilled v-if="lastResult.ok" class="h-10 w-10 shrink-0 text-emerald-600" />
        <CircleCloseFilled v-else class="h-10 w-10 shrink-0 text-rose-600" />
        <div class="min-w-0 flex-1">
          <p class="m-0 text-[18px] font-black tracking-[-0.01em]">{{ lastResult.message }}</p>
          <p class="mt-1 mb-0 font-mono text-[13px] opacity-80">
            {{ lastResult.code }} · {{ lastResult.gateId }} · {{ lastResult.time }}
          </p>
        </div>
      </div>

      <div class="grid gap-6 lg:grid-cols-12">
        <!-- Left: Manual / USB Gun + Camera Scanner -->
        <div class="space-y-5 lg:col-span-7">
          <BaseCard>
            <h2 class="m-0 text-[16px] font-extrabold text-ink">
              {{ isZh ? '1. 扫码枪 / 手动输码核销' : '1. Ticket Code / USB Scanner Input' }}
            </h2>
            <p class="mt-1 mb-4 text-[13px] text-ink-3">
              {{
                isZh
                  ? '输入或用外接扫码枪扫入票码（如 TKT-81B8387F），按回车即刻触发防重锁与原子核销。'
                  : 'Enter or scan a ticket code (e.g. TKT-81B8387F) and press Enter for atomic gate check-in.'
              }}
            </p>

            <form class="space-y-3" @submit.prevent="verifyCode(manualCode)">
              <div class="grid gap-3 sm:grid-cols-3">
                <div>
                  <label class="mb-1 block text-[11px] font-bold uppercase tracking-[0.04em] text-ink-3">
                    {{ isZh ? '闸机通道' : 'Gate ID' }}
                  </label>
                  <select
                    v-model="gateId"
                    class="h-11 w-full rounded-[10px] border border-line bg-surface px-3 text-[14px] font-semibold text-ink outline-none focus:border-ink"
                  >
                    <option value="GATE-A1">GATE-A1</option>
                    <option value="GATE-A2">GATE-A2</option>
                    <option value="GATE-VIP">GATE-VIP</option>
                    <option value="MOBILE-01">MOBILE-01</option>
                  </select>
                </div>
                <div class="sm:col-span-2">
                  <label class="mb-1 block text-[11px] font-bold uppercase tracking-[0.04em] text-ink-3">
                    {{ isZh ? '电子票核销码' : 'Ticket Code' }}
                  </label>
                  <input
                    ref="codeInputRef"
                    v-model="manualCode"
                    type="text"
                    placeholder="TKT-XXXXXXXX"
                    class="h-11 w-full rounded-[10px] border border-line bg-surface px-3.5 font-mono text-[15px] font-bold uppercase text-ink outline-none focus:border-ink"
                  />
                </div>
              </div>
              <div class="flex flex-wrap gap-2.5 pt-1">
                <BaseButton type="submit" :loading="verifying">
                  {{ isZh ? '立即核销放行' : 'Verify & Admit' }}
                </BaseButton>
                <label
                  class="inline-flex h-10 cursor-pointer items-center gap-1.5 rounded-full border border-line bg-surface px-4 text-[13px] font-bold text-ink transition hover:border-ink"
                >
                  <Upload class="h-4 w-4" />
                  <span>{{ isZh ? '上传二维码截图识别' : 'Scan QR Image' }}</span>
                  <input type="file" accept="image/*" class="hidden" @change="handleImageUpload" />
                </label>
              </div>
            </form>
          </BaseCard>

          <BaseCard>
            <div class="flex flex-wrap items-center justify-between gap-3">
              <div>
                <h2 class="m-0 text-[16px] font-extrabold text-ink">
                  {{ isZh ? '2. 摄像头实时扫 QR Code' : '2. Live Camera QR Scanner' }}
                </h2>
                <p class="mt-1 mb-0 text-[12px] text-ink-3">
                  {{
                    barcodeSupported
                      ? isZh ? '浏览器原生 QR 引擎就绪，对准票夹二维码自动核销。' : 'Native QR engine ready — point camera at an e-ticket QR code.'
                      : isZh ? '当前浏览器未开放 BarcodeDetector，可开启预览或改用上方输码核销。' : 'BarcodeDetector unavailable on this browser — use manual input above.'
                  }}
                </p>
              </div>
              <BaseButton v-if="!cameraActive" variant="secondary" @click="startCamera">
                <Camera class="h-4 w-4" />
                {{ isZh ? '开启摄像头' : 'Start Camera' }}
              </BaseButton>
              <BaseButton v-else variant="danger" @click="stopCamera">
                {{ isZh ? '关闭摄像头' : 'Stop Camera' }}
              </BaseButton>
            </div>

            <div
              v-if="cameraActive"
              class="relative mt-4 overflow-hidden rounded-[14px] border border-line bg-black"
            >
              <video ref="videoRef" playsinline muted class="h-64 w-full object-cover" />
              <div class="pointer-events-none absolute inset-0 flex items-center justify-center">
                <div class="h-40 w-40 rounded-2xl border-2 border-brand/90 shadow-[0_0_0_9999px_rgba(0,0,0,0.35)]" />
              </div>
            </div>
          </BaseCard>
        </div>

        <!-- Right: Live Gate Log -->
        <div class="lg:col-span-5">
          <BaseCard>
            <h2 class="m-0 text-[16px] font-extrabold text-ink">
              {{ isZh ? '本场次实时核销流水' : 'Session Gate Log' }}
            </h2>
            <p class="mt-1 mb-4 text-[12px] text-ink-3">
              {{ isZh ? '支持重复刷码 409 拦截与已退票 VOID 实时告警。' : 'Logs every admitted ticket and duplicate/void rejection.' }}
            </p>

            <div v-if="!scanHistory.length" class="py-12 text-center text-[13px] text-ink-3">
              {{ isZh ? '暂无核销记录，扫码或输入票码即可开始。' : 'No scans yet. Scan a QR code or enter a ticket code.' }}
            </div>

            <div v-else class="space-y-2.5">
              <div
                v-for="item in scanHistory"
                :key="item.id"
                class="flex items-start justify-between gap-3 rounded-[10px] border border-line bg-canvas px-3.5 py-2.5"
              >
                <div class="min-w-0">
                  <p class="m-0 font-mono text-[13px] font-black text-ink">{{ item.code }}</p>
                  <p class="mt-0.5 mb-0 text-[12px]" :class="item.ok ? 'text-emerald-700' : 'text-rose-600'">
                    {{ item.message }}
                  </p>
                </div>
                <div class="shrink-0 text-right text-[11px] text-ink-3">
                  <div>{{ item.gateId }}</div>
                  <div class="tabular-nums">{{ item.time }}</div>
                </div>
              </div>
            </div>
          </BaseCard>
        </div>
      </div>
    </div>
  </div>
</template>
