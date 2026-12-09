import { useState } from 'react'
import { useGetWeeklyReport } from '@/api/generated/weekly/weekly'
import { Modal, primaryButtonClass, secondaryButtonClass } from '@/components/Modal'
import { toErrorMessage } from '@/lib/api-error'

/** 팀 주간 보고서 초안: 볼 수 있는 사업의 그 주 업데이트를 모은 마크다운 (AI 요약 없음). 복사해서 쓴다 */
export function WeeklyReportModal({ onClose }: { onClose: () => void }) {
  const [week, setWeek] = useState('')
  const { data, isLoading, isError, error } = useGetWeeklyReport(week ? { week } : undefined)
  const [copied, setCopied] = useState(false)
  const copy = async () => {
    if (!data?.markdown) return
    await navigator.clipboard.writeText(data.markdown)
    setCopied(true)
  }
  return (
    <Modal title="주간 보고서 초안" subtitle={data ? `${data.week} · 작성 ${data.submittedCount}건` : undefined}
      onClose={onClose} widthClass="max-w-3xl"
      footer={<>
        {copied && <span role="status" className="mr-auto self-center text-xs text-emerald-700">복사했습니다.</span>}
        <button type="button" onClick={onClose} className={secondaryButtonClass}>닫기</button>
        <button type="button" onClick={copy} disabled={!data?.markdown} className={primaryButtonClass}>복사</button>
      </>}>
      <div className="space-y-3 px-6 py-5">
        <div className="flex items-center gap-2 text-sm">
          <label htmlFor="report-week" className="text-slate-600">주차</label>
          <input id="report-week" type="week" value={week} onChange={(e) => { setWeek(e.target.value); setCopied(false) }}
            className="rounded-md border border-slate-300 px-2 py-1 text-sm" />
          <span className="text-xs text-slate-400">비우면 이번 주. 내가 볼 수 있는 사업만 모읍니다.</span>
        </div>
        {isLoading && <div className="h-60 animate-pulse rounded bg-slate-100" />}
        {isError && <p className="text-sm text-red-600">{toErrorMessage(error, '보고서를 만들지 못했습니다.')}</p>}
        {data && (
          <pre aria-label="보고서 마크다운" className="max-h-[50vh] overflow-auto whitespace-pre-wrap rounded-md bg-slate-50 p-4 text-xs leading-relaxed text-slate-800">
            {data.markdown}
          </pre>
        )}
      </div>
    </Modal>
  )
}
