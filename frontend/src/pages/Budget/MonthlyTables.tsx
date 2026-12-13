import type { BaseEventResponse, BudgetMonthRow } from '@/api/generated/model'
import { formatMillion, formatPercent } from '@/lib/money'

const monthLabel = (m?: string) => (m ? m.replace('-', '.') : '')

function Amount({ v }: { v?: number | null }) {
  if (v == null) return <span className="text-slate-400">—</span>
  return <><span className={`font-semibold ${v < 0 ? 'text-red-600' : 'text-slate-900'}`}>{v.toLocaleString('ko-KR')}</span> <span className="text-[11px] text-slate-500">백만원</span></>
}

function RateBar({ rate }: { rate?: number | null }) {
  const w = Math.min(100, Math.max(0, rate ?? 0))
  return (
    <span className="inline-flex items-center justify-end gap-2">
      <span className="h-1.5 w-20 overflow-hidden rounded-full bg-slate-200" aria-hidden="true">
        <span className="block h-full rounded-full bg-blue-600" style={{ width: `${w}%` }} />
      </span>
      <span className="w-14 text-right tabular-nums">{formatPercent(rate)}</span>
    </span>
  )
}

function MonthCell({ row, baseEvent }: { row: BudgetMonthRow; baseEvent?: BaseEventResponse }) {
  return (
    <td className="px-4 py-3">
      {monthLabel(row.month)}
      {row.baseEventMonth && baseEvent && (
        <span className="ml-2 rounded bg-violet-100 px-1.5 py-0.5 text-xs font-medium text-violet-700">{baseEvent.name} 예정</span>
      )}
    </td>
  )
}

const rowClass = (r: BudgetMonthRow) =>
  `border-t border-slate-100 ${r.baseEventMonth ? 'bg-violet-50 shadow-[inset_3px_0_0_#7c3aed]' : ''}`

/**
 * 월별 소계·누계 (design 4.11). 값은 모두 서버 계산(백만원). 금액 권한이 없으면 금액 칸은 "—"이고 집행률만 보인다.
 */
export function MonthlyTables({ monthly, baseEvent }: { monthly: BudgetMonthRow[]; baseEvent?: BaseEventResponse }) {
  if (monthly.length === 0) {
    return <p className="rounded-xl border border-dashed border-slate-300 py-8 text-center text-sm text-slate-400">월별로 집계할 항목이 없습니다.</p>
  }
  const last = monthly[monthly.length - 1]
  const th = 'px-4 py-2.5 text-xs font-semibold text-slate-600'

  return (
    <div className="grid gap-6">
      <section className="rounded-xl border border-slate-200 bg-white p-5">
        <h2 className="text-base font-bold text-slate-900">월별 소계</h2>
        <p className="mt-1 text-xs text-slate-500">계획은 계획일의 월, 집행은 실집행일의 월에 집계합니다. 입력이 불완전한 항목은 빠집니다.</p>
        <table className="mt-3 w-full text-sm">
          <thead className="bg-slate-50">
            <tr><th className={`${th} text-left`}>월</th><th className={`${th} text-right`}>계획금액</th>
              <th className={`${th} text-right`}>집행금액</th><th className={`${th} text-right`}>누적 집행률</th></tr>
          </thead>
          <tbody>
            {monthly.map((r) => (
              <tr key={r.month} className={rowClass(r)}>
                <MonthCell row={r} baseEvent={baseEvent} />
                <td className="px-4 py-3 text-right"><Amount v={r.plannedMillion} /></td>
                <td className="px-4 py-3 text-right"><Amount v={r.executedMillion} /></td>
                <td className="px-4 py-3 text-right"><RateBar rate={r.cumRate} /></td>
              </tr>
            ))}
            <tr className="border-t-2 border-slate-200 font-semibold">
              <td className="px-4 py-3">합계</td>
              <td className="px-4 py-3 text-right">{formatMillion(last.cumPlannedMillion)}</td>
              <td className="px-4 py-3 text-right">{formatMillion(last.cumExecutedMillion)}</td>
              <td className="px-4 py-3 text-right"><RateBar rate={last.cumRate} /></td>
            </tr>
          </tbody>
        </table>
      </section>

      <section className="rounded-xl border border-slate-200 bg-white p-5">
        <h2 className="text-base font-bold text-slate-900">월별 누계</h2>
        <p className="mt-1 text-xs text-slate-500">월별 소계를 첫 달부터 차례로 더한 값입니다. 잔여 = 누계 계획금액 − 누계 집행금액이며, 계획보다 많이 집행했으면 음수로 표시됩니다.</p>
        <table className="mt-3 w-full text-sm">
          <thead className="bg-slate-50">
            <tr><th className={`${th} text-left`}>월</th><th className={`${th} text-right`}>누계 계획금액</th>
              <th className={`${th} text-right`}>누계 집행금액</th><th className={`${th} text-right`}>잔여</th>
              <th className={`${th} text-right`}>누계 집행률</th></tr>
          </thead>
          <tbody>
            {monthly.map((r) => (
              <tr key={r.month} className={rowClass(r)}>
                <MonthCell row={r} baseEvent={baseEvent} />
                <td className="px-4 py-3 text-right"><Amount v={r.cumPlannedMillion} /></td>
                <td className="px-4 py-3 text-right"><Amount v={r.cumExecutedMillion} /></td>
                <td className="px-4 py-3 text-right"><Amount v={r.remainingMillion} /></td>
                <td className="px-4 py-3 text-right"><RateBar rate={r.cumRate} /></td>
              </tr>
            ))}
          </tbody>
        </table>
      </section>
    </div>
  )
}
