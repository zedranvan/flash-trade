import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import { formatCurrencyMinor, fxApi, localeApi } from '../api/client'
import type { FxRate } from '../types'

const STORAGE_KEY = 'flashtrade_currency'
const LOCALE_STORAGE_KEY = 'flashtrade_locale'
const ZH_CURRENCIES = new Set(['CNY', 'HKD'])

const DEFAULT_RATES: FxRate[] = [
  { currency: 'USD', baseCurrency: 'USD', rateFromBase: 1, minorUnitScale: 100, source: 'SEED', rateDate: null, updatedAt: null },
  { currency: 'CNY', baseCurrency: 'USD', rateFromBase: 7.24, minorUnitScale: 100, source: 'SEED', rateDate: null, updatedAt: null },
  { currency: 'HKD', baseCurrency: 'USD', rateFromBase: 7.78, minorUnitScale: 100, source: 'SEED', rateDate: null, updatedAt: null },
  { currency: 'JPY', baseCurrency: 'USD', rateFromBase: 151.5, minorUnitScale: 1, source: 'SEED', rateDate: null, updatedAt: null },
  { currency: 'EUR', baseCurrency: 'USD', rateFromBase: 0.92, minorUnitScale: 100, source: 'SEED', rateDate: null, updatedAt: null },
  { currency: 'SGD', baseCurrency: 'USD', rateFromBase: 1.34, minorUnitScale: 100, source: 'SEED', rateDate: null, updatedAt: null },
  { currency: 'GBP', baseCurrency: 'USD', rateFromBase: 0.79, minorUnitScale: 100, source: 'SEED', rateDate: null, updatedAt: null },
]

export const useCurrencyStore = defineStore('currency', () => {
  const rates = ref<FxRate[]>(DEFAULT_RATES)
  const loaded = ref(false)
  const geoBootstrapped = ref(false)
  const detectedCountry = ref<string>('')
  const activeCurrency = ref<string>(localStorage.getItem(STORAGE_KEY) || 'USD')
  const activeLocale = ref<'en' | 'zh'>(
    localStorage.getItem(LOCALE_STORAGE_KEY) === 'zh'
      ? 'zh'
      : localStorage.getItem(LOCALE_STORAGE_KEY) === 'en'
        ? 'en'
        : ZH_CURRENCIES.has(localStorage.getItem(STORAGE_KEY) || 'USD')
          ? 'zh'
          : 'en'
  )

  const activeRate = computed<FxRate>(() => {
    const found = rates.value.find((r) => r.currency === activeCurrency.value)
    return found || rates.value[0] || DEFAULT_RATES[0]
  })

  const isForeign = computed(() => activeRate.value.currency !== 'USD')

  async function bootstrapGeoLocale() {
    if (geoBootstrapped.value) return
    geoBootstrapped.value = true
    const hasManualPref =
      Boolean(localStorage.getItem(STORAGE_KEY)) || Boolean(localStorage.getItem(LOCALE_STORAGE_KEY))
    if (hasManualPref) return
    try {
      const detected = await localeApi.detect()
      detectedCountry.value = detected.countryCode || ''
      if (detected.suggestedCurrency && rates.value.some((r) => r.currency === detected.suggestedCurrency)) {
        activeCurrency.value = detected.suggestedCurrency
        localStorage.setItem(STORAGE_KEY, detected.suggestedCurrency)
      }
      const nextLocale: 'en' | 'zh' = detected.locale === 'zh' ? 'zh' : 'en'
      activeLocale.value = nextLocale
      localStorage.setItem(LOCALE_STORAGE_KEY, nextLocale)
    } catch {
      // Keep default USD/en if edge detect endpoint is unreachable
    }
  }

  async function loadRates(force = false) {
    if (loaded.value && !force) return
    try {
      const list = await fxApi.listRates()
      if (list && list.length > 0) {
        rates.value = list
        if (!list.some((r) => r.currency === activeCurrency.value)) {
          activeCurrency.value = 'USD'
          localStorage.setItem(STORAGE_KEY, 'USD')
        }
      }
      loaded.value = true
    } catch {
      // Keep default seed rates if backend FX endpoint is temporarily unavailable
    }
  }

  function setCurrency(code: string) {
    const normalized = code.trim().toUpperCase()
    if (!rates.value.some((r) => r.currency === normalized)) return
    activeCurrency.value = normalized
    localStorage.setItem(STORAGE_KEY, normalized)
    const mappedLocale: 'en' | 'zh' = ZH_CURRENCIES.has(normalized) ? 'zh' : 'en'
    activeLocale.value = mappedLocale
    localStorage.setItem(LOCALE_STORAGE_KEY, mappedLocale)
  }

  function setLocale(lang: 'en' | 'zh') {
    activeLocale.value = lang
    localStorage.setItem(LOCALE_STORAGE_KEY, lang)
  }

  function convertUsdCentsToMinor(usdCents: number): number {
    if (!usdCents || usdCents <= 0) return 0
    const rate = activeRate.value
    if (rate.currency === 'USD') return usdCents
    const scale = rate.minorUnitScale > 0 ? rate.minorUnitScale : 100
    return Math.round((usdCents / 100) * Number(rate.rateFromBase) * scale)
  }

  function formatUsdCents(usdCents: number | null | undefined): string {
    const minor = convertUsdCentsToMinor(usdCents ?? 0)
    return formatCurrencyMinor(minor, activeRate.value.currency, activeRate.value.minorUnitScale)
  }

  return {
    rates,
    activeCurrency,
    activeLocale,
    detectedCountry,
    activeRate,
    isForeign,
    bootstrapGeoLocale,
    loadRates,
    setCurrency,
    setLocale,
    convertUsdCentsToMinor,
    formatUsdCents,
  }
})
