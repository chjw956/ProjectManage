/** 원 단위 금액을 백만원으로 변환하고 천 단위 콤마를 붙여 반환. 예: 10927000000 → "10,927백만원" */
export function formatMillions(wonAmount: number | null | undefined): string {
  if (wonAmount == null) return '—'
  const millions = Math.round(wonAmount / 1_000_000)
  return `${millions.toLocaleString('ko-KR')}백만원`
}

/** 집행률을 "%"로 반환. 예: 0.734 → "73%" */
export function formatRate(rate: number): string {
  return `${Math.round(rate * 100)}%`
}

/** 서버가 백만원으로 바꾼 값을 표시. 예: 1317 → "1,317백만원". 값이 없으면 "—" */
export function formatMillion(million: number | null | undefined): string {
  if (million == null) return '—'
  return `${million.toLocaleString('ko-KR')}백만원`
}

/** 서버가 계산한 % 값(소수 1자리)을 표시. 예: 35.2 → "35.2%". 값이 없으면 "—" */
export function formatPercent(rate: number | null | undefined): string {
  if (rate == null) return '—'
  return `${rate.toLocaleString('ko-KR', { maximumFractionDigits: 1 })}%`
}
