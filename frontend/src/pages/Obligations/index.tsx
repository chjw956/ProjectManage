import { Link, useSearchParams } from 'react-router-dom'
import { useGetObligationCalendar } from '@/api/generated/obligation/obligation'
import { calendarRange, monthStart } from '@/features/obligations/calendar-utils'
import { MonthCalendar } from '@/features/obligations/MonthCalendar'
import { toErrorMessage } from '@/lib/api-error'
import { OBLIGATION_STATUS_COLOR, OBLIGATION_STATUS_LABEL, OBLIGATION_TYPE_LABEL } from '@/lib/constants'
import { displayDDay, formatDate } from '@/lib/date'

/**
 * 전체 의무 일정 캘린더 (slice-evidence.md §B). 내가 볼 수 있는 정부사업의 보고·정산 기한을 한 달씩.
 * 달은 URL(month), 일정을 누르면 그 사업의 정부사업 화면으로 간다(수정은 거기서 PM이).
 */
export function ObligationsPage() {
  const [params, setParams] = useSearchParams()
  const month = monthStart(params.get('month'))
  const range = calendarRange(month)
  const { data, isLoading, isError, error } = useGetObligationCalendar(range)
  const selected = params.get('obligation') ? Number(params.get('obligation')) : null
  const picked = (data ?? []).find((o) => o.obligationId === selected)
  const set = (k: string, v: string | null) => {
    const next = new URLSearchParams(params)
    if (v) next.set(k, v)
    else next.delete(k)
    setParams(next, { replace: true })
  }

  return (
    <div className="flex flex-1 flex-col gap-5 p-6">
      <div>
        <h1 className="text-xl font-bold text-slate-900">의무 일정</h1>
        <p className="mt-1 text-xs text-slate-500">내가 볼 수 있는 정부사업의 보고·정산·성과 보고 기한입니다. 완료는 취소선, 기한 초과는 빨간 테두리로 표시합니다.</p>
      </div>
      {isError && <p className="text-sm text-red-600">{toErrorMessage(error, '의무 일정을 불러오지 못했습니다.')}</p>}
      {isLoading && <div className="h-96 animate-pulse rounded-xl bg-slate-100" />}
      {data && (
        <>
          <MonthCalendar month={month} items={data} showProject
            onMonthChange={(m) => set('month', m)} onOpen={(o) => set('obligation', String(o.obligationId))} />
          {data.length === 0 && <p className="text-center text-sm text-slate-400">이 기간에 의무 일정이 없습니다.</p>}
        </>
      )}
      {picked && (
        <div role="dialog" aria-label={picked.title} className="rounded-xl border border-slate-200 bg-white p-4 text-sm shadow-sm">
          <div className="flex items-start gap-3">
            <div className="mr-auto">
              <p className="text-xs text-slate-500">{picked.projectName} · {OBLIGATION_TYPE_LABEL[picked.type ?? ''] ?? picked.type}</p>
              <p className="font-semibold text-slate-900">{picked.title}</p>
              <p className="mt-1 text-slate-600">
                기한 {formatDate(picked.deadline)}
                {picked.status !== 'DONE' && <span className="ml-2 font-semibold">{displayDDay(picked.dDay ?? 0)}</span>}
                <span className={`ml-2 rounded-full px-2 py-0.5 text-xs ${OBLIGATION_STATUS_COLOR[picked.status ?? '']}`}>{OBLIGATION_STATUS_LABEL[picked.status ?? '']}</span>
              </p>
            </div>
            <Link to={`/projects/${picked.projectId}/gov?obligation=${picked.obligationId}`} className="text-blue-600 hover:underline">사업에서 보기</Link>
            <button type="button" aria-label="닫기" onClick={() => set('obligation', null)} className="text-slate-400 hover:text-slate-700">✕</button>
          </div>
        </div>
      )}
    </div>
  )
}
