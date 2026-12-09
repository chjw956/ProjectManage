import { useState } from 'react'
import { useParams } from 'react-router-dom'
import { useGetWeeklyOverview, useSubmitWeekly } from '@/api/generated/weekly/weekly'
import type { WeeklyUpdateResponse } from '@/api/generated/model'
import { FormError, ServerError, inputClass, primaryButtonClass } from '@/components/Modal'
import { useProjectAccess } from '@/features/collab/useProjectAccess'
import { useInvalidateRecords } from '@/features/records/useInvalidateRecords'
import { toErrorMessage } from '@/lib/api-error'
import { formatDate } from '@/lib/date'

const FIELDS = [
  { key: 'doneText', label: '이번 주 한 일', rows: 4 },
  { key: 'todoText', label: '다음 주 할 일', rows: 4 },
  { key: 'issuesText', label: '이슈·요청 사항', rows: 2 },
] as const
type FormState = { doneText: string; todoText: string; issuesText: string; statusChange: string }
const empty: FormState = { doneText: '', todoText: '', issuesText: '', statusChange: '' }

function fromUpdate(u?: WeeklyUpdateResponse): FormState {
  return u ? { doneText: u.doneText ?? '', todoText: u.todoText ?? '', issuesText: u.issuesText ?? '', statusChange: u.statusChange ?? '' } : empty
}

function UpdateCard({ u }: { u: WeeklyUpdateResponse }) {
  return (
    <li className="rounded-xl border border-slate-200 bg-white p-4">
      <p className="text-xs text-slate-500">
        <span className="font-semibold text-slate-700">{u.week}</span> ({formatDate(u.weekStart)} 주) · {u.authorName ?? '—'}
      </p>
      {u.statusChange && <p className="mt-1 text-xs font-medium text-orange-700">상태 변경: {u.statusChange}</p>}
      <div className="mt-2 grid gap-3 text-sm md:grid-cols-3">
        {FIELDS.map((f) => (
          <div key={f.key}>
            <h3 className="text-xs font-medium text-slate-400">{f.label}</h3>
            <p className="mt-0.5 whitespace-pre-wrap text-slate-700">{u[f.key] || '—'}</p>
          </div>
        ))}
      </div>
    </li>
  )
}

/** 이번 주 폼. 초기값은 제출본에서, 제출본이 바뀌면 부모가 key로 새로 만든다 */
function WeeklyForm({ projectId, week, current, onSaved }: {
  projectId: number; week?: string; current?: WeeklyUpdateResponse; onSaved: () => void
}) {
  const [form, setForm] = useState<FormState>(() => fromUpdate(current))
  const [touched, setTouched] = useState(false)
  const [saved, setSaved] = useState(false)
  const submit = useSubmitWeekly({ mutation: { onSuccess: () => { onSaved(); setSaved(true) } } })
  const valid = form.doneText.trim() || form.todoText.trim()
  const onSubmit = () => {
    setTouched(true)
    setSaved(false)
    if (!valid) return
    submit.mutate({ projectId, data: { week, ...form } })
  }
  return (
    <div className="space-y-3">
      <div className="grid gap-3 md:grid-cols-2">
        {FIELDS.slice(0, 2).map((f) => (
          <div key={f.key}>
            <label htmlFor={`w-${f.key}`} className="block text-sm font-medium text-gray-700">{f.label}</label>
            <textarea id={`w-${f.key}`} rows={f.rows} value={form[f.key]} placeholder="- 한 줄에 하나씩"
              onChange={(e) => setForm({ ...form, [f.key]: e.target.value })} className={inputClass} />
          </div>
        ))}
      </div>
      <FormError message={touched && !valid ? '한 일이나 할 일 중 하나는 적어 주세요' : null} />
      <div>
        <label htmlFor="w-issuesText" className="block text-sm font-medium text-gray-700">이슈·요청 사항</label>
        <textarea id="w-issuesText" rows={2} value={form.issuesText} onChange={(e) => setForm({ ...form, issuesText: e.target.value })} className={inputClass} />
      </div>
      <div>
        <label htmlFor="w-statusChange" className="block text-sm font-medium text-gray-700">
          상태 변경 <span className="text-xs font-normal text-slate-400">있을 때만 (예: 단계 설계 → 개발)</span>
        </label>
        <input id="w-statusChange" maxLength={200} value={form.statusChange} onChange={(e) => setForm({ ...form, statusChange: e.target.value })} className={inputClass} />
      </div>
      <div className="flex items-center justify-end gap-3">
        {saved && <span role="status" className="text-xs text-emerald-700">저장했습니다.</span>}
        <button type="button" onClick={onSubmit} disabled={submit.isPending} className={primaryButtonClass}>
          {current ? '수정 제출' : '제출'}
        </button>
      </div>
      <ServerError message={submit.error ? toErrorMessage(submit.error) : null} />
    </div>
  )
}

/** 주간 업데이트 (design 4.7, slice-collab-work §G). 정형 폼 4칸, 사업·주차당 1건 */
export function WeeklyPage() {
  const { projectId: pid } = useParams<{ projectId: string }>()
  const projectId = Number(pid)
  const { data, isLoading, isError, error } = useGetWeeklyOverview(projectId)
  const { canWrite } = useProjectAccess(projectId)
  const invalidate = useInvalidateRecords(projectId)
  const past = (data?.history ?? []).filter((u) => u.week !== data?.currentWeek)

  return (
    <div className="flex flex-1 flex-col p-6">
      <div className="mb-4">
        <h1 className="text-xl font-bold text-slate-900">주간 업데이트</h1>
        <p className="mt-1 text-xs text-slate-500">주 1회 5분. 제출하면 타임라인과 대시보드에 반영되고, 같은 주에 다시 내면 고쳐집니다.</p>
      </div>
      {isLoading && <div className="h-60 animate-pulse rounded-xl bg-slate-100" />}
      {isError && <p className="text-sm text-red-600">{toErrorMessage(error, '주간 업데이트를 불러오지 못했습니다.')}</p>}
      {data && (
        <>
          <section aria-label="이번 주 업데이트" className="mb-6 rounded-xl border border-slate-200 bg-white p-5">
            <div className="mb-3 flex items-center gap-2">
              <h2 className="text-sm font-semibold text-slate-800">이번 주 {data.currentWeek}</h2>
              <span className="text-xs text-slate-500">({formatDate(data.currentWeekStart)} 주)</span>
              <span className={`ml-auto rounded-full px-2 py-0.5 text-xs ${data.current ? 'bg-emerald-50 text-emerald-700' : 'bg-orange-50 text-orange-700'}`}>
                {data.current ? '제출함' : '미작성'}
              </span>
            </div>
            {canWrite ? (
              <WeeklyForm key={data.current?.updateId ?? 'new'} projectId={projectId} week={data.currentWeek}
                current={data.current} onSaved={invalidate} />
            ) : data.current ? (
              <ul><UpdateCard u={data.current} /></ul>
            ) : (
              <p className="py-4 text-center text-sm text-slate-400">이번 주 업데이트가 아직 없습니다.</p>
            )}
          </section>

          <h2 className="mb-2 text-sm font-semibold text-slate-700">지난 업데이트</h2>
          {past.length === 0
            ? <p className="text-sm text-slate-400">지난 업데이트가 없습니다.</p>
            : <ul className="space-y-3">{past.map((u) => <UpdateCard key={u.updateId} u={u} />)}</ul>}
        </>
      )}
    </div>
  )
}
