import type { PaymentResponse } from '@/api/generated/model'
import { EXECUTOR_LABEL, TIMING_LABEL } from '@/lib/constants'
import { formatMillion } from '@/lib/money'

/** 항목 행의 보조 줄: 계획금액 · 집행 주체 · 시기 (금액 권한이 없으면 금액은 빠진다) */
export function paymentMeta(p: PaymentResponse): string {
  const parts: string[] = []
  if (!p.amountMasked) parts.push(p.plannedMillion != null ? `계획 ${formatMillion(p.plannedMillion)}` : '계획금액 미정')
  parts.push(p.executorType ? EXECUTOR_LABEL[p.executorType] : '주체 미지정')
  if (p.timing) parts.push(TIMING_LABEL[p.timing] ?? p.timing)
  return parts.join(' · ')
}
