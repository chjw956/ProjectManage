import { useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { useSearchParams } from 'react-router-dom'
import { useListEvidenceTypes } from '@/api/generated/evidence/evidence'
import type { TemplateDetail, TemplateItemSpec } from '@/api/generated/model'
import {
  useCopyTemplate, useCreateTemplate, useGetTemplate, useListTemplates, usePreviewTemplate, useUpdateTemplate,
} from '@/api/generated/project-template/project-template'
import { EmptyState } from '@/components/EmptyState'
import { ServerError, inputClass, primaryButtonClass, secondaryButtonClass } from '@/components/Modal'
import { toErrorMessage } from '@/lib/api-error'
import { formatDate } from '@/lib/date'

const KIND_LABEL: Record<string, string> = {
  PROCESS: '공정', TASK: '세부 Task', MILESTONE: '마일스톤', OBLIGATION: '의무 일정', BUDGET_LINE: '비목',
}
const OBLIGATION_TYPES = [['REPORT', '보고'], ['SETTLEMENT', '정산'], ['OUTCOME', '성과 보고'], ['OTHER', '기타']]
const MILESTONE_TYPES = [['', '없음'], ['REVIEW', '검토'], ['REPORT', '보고'], ['SUBMIT', '제출'], ['DELIVERY', '납품'],
  ['ESTABLISH', '설립'], ['DECISION', '결정']]
const cell = `${inputClass} !mt-0 py-1`

let seq = 0
const newKey = () => `n${++seq}`

function useRefreshTemplates() {
  const queryClient = useQueryClient()
  return () => queryClient.invalidateQueries({
    predicate: (q) => String(q.queryKey[0] ?? '').startsWith('/api/v1/project-templates'),
  })
}

// ---------------------------------------------------------------------------
// 항목 편집기
// ---------------------------------------------------------------------------

function ItemsEditor({ projectType, items, onChange }: {
  projectType: string; items: TemplateItemSpec[]; onChange: (items: TemplateItemSpec[]) => void
}) {
  const { data: evidenceTypes } = useListEvidenceTypes()
  const extraTypes = (evidenceTypes ?? []).filter((t) => t.defaultTarget !== 'OBLIGATION')
  const processes = items.filter((i) => i.kind === 'PROCESS')
  const set = (key: string, patch: Partial<TemplateItemSpec>) =>
    onChange(items.map((i) => (i.key === key ? { ...i, ...patch } : i)))
  const remove = (key: string) => onChange(items.filter((i) => i.key !== key && i.parentKey !== key))
  const add = (kind: string, parentKey?: string) => {
    const item: TemplateItemSpec = {
      key: newKey(), kind, name: '', anchor: 'START', startOffset: kind === 'BUDGET_LINE' ? undefined : 0,
      ...(kind === 'PROCESS' || kind === 'TASK' ? { endOffset: 29 } : {}),
      ...(kind === 'TASK' ? { parentKey } : {}),
      ...(kind === 'OBLIGATION' ? { obligationType: 'REPORT', evidenceTypeIds: [] } : {}),
      evidenceTypeIds: [],
    }
    if (kind === 'TASK') {
      // 공정의 마지막 Task 뒤에 넣는다
      const last = items.reduce((at, i, idx) => (i.key === parentKey || i.parentKey === parentKey ? idx : at), -1)
      onChange([...items.slice(0, last + 1), item, ...items.slice(last + 1)])
    } else {
      onChange([...items, item])
    }
  }
  const num = (v: string) => (v.trim() === '' || Number.isNaN(Number(v)) ? undefined : Number(v))
  const kinds = projectType === 'GOV'
    ? ['PROCESS', 'MILESTONE', 'OBLIGATION', 'BUDGET_LINE'] : ['PROCESS', 'MILESTONE']

  return (
    <div className="space-y-4">
      {kinds.map((kind) => {
        const rows = kind === 'PROCESS'
          ? items.filter((i) => i.kind === 'PROCESS' || i.kind === 'TASK')
          : items.filter((i) => i.kind === kind)
        return (
          <section key={kind}>
            <div className="mb-1 flex items-center gap-2">
              <h4 className="text-sm font-semibold text-slate-800">{kind === 'PROCESS' ? '공정·세부 Task' : KIND_LABEL[kind]}</h4>
              <span className="text-xs text-slate-400">{rows.length}</span>
              <button type="button" onClick={() => add(kind)} className="ml-auto text-xs text-blue-600 hover:underline">
                + {KIND_LABEL[kind]}
              </button>
            </div>
            {rows.length === 0 ? <p className="text-xs text-slate-400">없음</p> : (
              <table className="w-full text-xs">
                <thead className="text-slate-500">
                  <tr>
                    <th className="text-left">이름</th>
                    {kind !== 'BUDGET_LINE' && <><th className="w-24 text-left">기준</th><th className="w-20 text-left">{kind === 'PROCESS' ? '시작(일)' : '날짜(일)'}</th></>}
                    {kind === 'PROCESS' && <th className="w-20 text-left">종료(일)</th>}
                    {kind === 'MILESTONE' && <th className="w-24 text-left">유형</th>}
                    {kind === 'OBLIGATION' && <><th className="w-24 text-left">유형</th><th className="text-left">추가 증빙</th></>}
                    <th className="w-16" />
                  </tr>
                </thead>
                <tbody>
                  {rows.map((i) => (
                    <tr key={i.key} className="border-t border-slate-100 align-top">
                      <td className={`py-1 pr-1 ${i.kind === 'TASK' ? 'pl-5' : ''}`}>
                        <input aria-label={`${KIND_LABEL[i.kind ?? '']} 이름`} value={i.name ?? ''} placeholder={KIND_LABEL[i.kind ?? '']}
                          onChange={(e) => set(i.key!, { name: e.target.value })} className={cell} />
                      </td>
                      {kind !== 'BUDGET_LINE' && (
                        <>
                          <td className="pr-1">
                            <select aria-label="기준점" value={i.anchor ?? 'START'} onChange={(e) => set(i.key!, { anchor: e.target.value })} className={cell}>
                              <option value="START">시작일</option><option value="END">종료일</option>
                            </select>
                          </td>
                          <td className="pr-1">
                            <input aria-label="시작 오프셋" inputMode="numeric" value={i.startOffset ?? ''}
                              onChange={(e) => set(i.key!, { startOffset: num(e.target.value) })} className={cell} />
                          </td>
                        </>
                      )}
                      {kind === 'PROCESS' && (
                        <td className="pr-1">
                          <input aria-label="종료 오프셋" inputMode="numeric" value={i.endOffset ?? ''}
                            onChange={(e) => set(i.key!, { endOffset: num(e.target.value) })} className={cell} />
                        </td>
                      )}
                      {kind === 'MILESTONE' && (
                        <td className="pr-1">
                          <select aria-label="마일스톤 유형" value={i.milestoneType ?? ''} onChange={(e) => set(i.key!, { milestoneType: e.target.value || undefined })} className={cell}>
                            {MILESTONE_TYPES.map(([v, l]) => <option key={v} value={v}>{l}</option>)}
                          </select>
                        </td>
                      )}
                      {kind === 'OBLIGATION' && (
                        <>
                          <td className="pr-1">
                            <select aria-label="의무 일정 유형" value={i.obligationType ?? 'REPORT'} onChange={(e) => set(i.key!, { obligationType: e.target.value })} className={cell}>
                              {OBLIGATION_TYPES.map(([v, l]) => <option key={v} value={v}>{l}</option>)}
                            </select>
                          </td>
                          <td className="space-x-2 pr-1">
                            {extraTypes.map((t) => (
                              <label key={t.evidenceTypeId} className="inline-flex items-center gap-1">
                                <input type="checkbox" checked={(i.evidenceTypeIds ?? []).includes(t.evidenceTypeId!)}
                                  onChange={(e) => set(i.key!, {
                                    evidenceTypeIds: e.target.checked
                                      ? [...(i.evidenceTypeIds ?? []), t.evidenceTypeId!]
                                      : (i.evidenceTypeIds ?? []).filter((x) => x !== t.evidenceTypeId),
                                  })} />
                                {t.name}
                              </label>
                            ))}
                          </td>
                        </>
                      )}
                      <td className="whitespace-nowrap text-right">
                        {i.kind === 'PROCESS' && (
                          <button type="button" onClick={() => add('TASK', i.key)} className="mr-2 text-blue-600 hover:underline">+Task</button>
                        )}
                        <button type="button" aria-label={`${i.name || KIND_LABEL[i.kind ?? '']} 삭제`} onClick={() => remove(i.key!)}
                          className="text-slate-500 hover:text-red-600">삭제</button>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </section>
        )
      })}
      {processes.length > 0 && (
        <p className="text-xs text-slate-400">일 = 기준점(협약 시작일·종료일)에서 며칠 뒤. 음수는 앞. Task가 공정 기간을 넘으면 공정을 늘립니다.</p>
      )}
    </div>
  )
}

// ---------------------------------------------------------------------------
// 미리 보기 (저장된 내용 기준)
// ---------------------------------------------------------------------------

function PreviewPanel({ templateId }: { templateId: number }) {
  const [start, setStart] = useState('')
  const { data, error } = usePreviewTemplate(templateId, { start }, { query: { enabled: !!start } })
  return (
    <section className="rounded-md border border-slate-200 p-3">
      <div className="flex items-end gap-2 text-xs text-slate-600">
        <label>협약 시작일로 미리 보기<input type="date" value={start} onChange={(e) => setStart(e.target.value)} className={inputClass} /></label>
        {data && <span className="pb-2">종료 {formatDate(data.end)} · 저장된 내용 기준</span>}
      </div>
      <ServerError message={error ? toErrorMessage(error) : null} />
      {data && (
        <table className="mt-2 w-full text-xs">
          <tbody>
            {(data.rows ?? []).map((r) => (
              <tr key={r.key} className="border-t border-slate-100">
                <td className="py-1 text-slate-500">{KIND_LABEL[r.kind ?? '']}</td>
                <td className={r.kind === 'TASK' ? 'pl-4' : ''}>{r.name}</td>
                <td className="text-right">{r.start ? formatDate(r.start) : '-'}{r.end && r.end !== r.start ? ` ~ ${formatDate(r.end)}` : ''}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </section>
  )
}

// ---------------------------------------------------------------------------
// 편집 화면
// ---------------------------------------------------------------------------

function TemplateEditor({ initial, onSaved }: { initial: TemplateDetail | null; onSaved: (id: number) => void }) {
  const refresh = useRefreshTemplates()
  const [name, setName] = useState(initial?.name ?? '')
  const [projectType, setProjectType] = useState(initial?.projectType ?? 'GOV')
  const [description, setDescription] = useState(initial?.description ?? '')
  const [months, setMonths] = useState(String(initial?.defaultMonths ?? 12))
  const [active, setActive] = useState(initial?.active ?? true)
  const [items, setItems] = useState<TemplateItemSpec[]>(initial?.items ?? [])
  const done = { mutation: { onSuccess: async (d: TemplateDetail) => { await refresh(); onSaved(d.templateId!) } } }
  const create = useCreateTemplate(done)
  const update = useUpdateTemplate(done)
  const copy = useCopyTemplate(done)
  const pending = create.isPending || update.isPending || copy.isPending

  const save = () => {
    const data = { name: name.trim(), projectType, description, defaultMonths: Number(months), active, items }
    if (initial) update.mutate({ templateId: initial.templateId!, data })
    else create.mutate({ data })
  }
  const err = create.error ?? update.error ?? copy.error

  return (
    <div className="space-y-4 rounded-lg border border-slate-200 bg-white p-4">
      <div className="grid grid-cols-[2fr_1fr_1fr_auto] items-end gap-2 text-xs text-slate-600">
        <label>템플릿 이름<input value={name} onChange={(e) => setName(e.target.value)} className={inputClass} /></label>
        <label>사업 유형
          <select value={projectType} disabled={!!initial} onChange={(e) => setProjectType(e.target.value)} className={inputClass}>
            <option value="GOV">정부</option><option value="INTERNAL">사내</option>
          </select>
        </label>
        <label>기본 기간(개월)<input inputMode="numeric" value={months} onChange={(e) => setMonths(e.target.value.replace(/\D/g, ''))} className={inputClass} /></label>
        <label className="flex items-center gap-1 pb-2"><input type="checkbox" checked={active} onChange={(e) => setActive(e.target.checked)} />사용</label>
      </div>
      <label className="block text-xs text-slate-600">설명<input value={description} onChange={(e) => setDescription(e.target.value)} className={inputClass} /></label>
      <ItemsEditor projectType={projectType} items={items} onChange={setItems} />
      <ServerError message={err ? toErrorMessage(err) : null} />
      <div className="flex justify-end gap-2">
        {initial && (
          <button type="button" disabled={pending} onClick={() => copy.mutate({ templateId: initial.templateId! })} className={secondaryButtonClass}>복제</button>
        )}
        <button type="button" disabled={pending || !name.trim() || !months} onClick={save} className={primaryButtonClass}>저장</button>
      </div>
      {initial && <PreviewPanel templateId={initial.templateId!} />}
    </div>
  )
}

/** 관리자 콘솔 "사업 템플릿" 탭 (PMO, slice-admin.md §E). 선택한 템플릿은 URL(?template=) */
export function TemplatesTab() {
  const [params, setParams] = useSearchParams()
  const selected = params.get('template')
  const { data, isLoading, isError } = useListTemplates({ includeInactive: true })
  const templateId = selected && selected !== 'new' ? Number(selected) : null
  const { data: detail, isLoading: detailLoading } = useGetTemplate(templateId ?? 0, { query: { enabled: templateId != null } })
  const select = (v: string | null) => setParams((prev) => {
    const next = new URLSearchParams(prev)
    if (v) next.set('template', v)
    else next.delete('template')
    return next
  }, { replace: true })

  return (
    <div className="grid grid-cols-[280px_1fr] gap-4">
      <aside className="space-y-2">
        <button type="button" onClick={() => select('new')} className={`${secondaryButtonClass} w-full`}>+ 새 템플릿</button>
        {isLoading && <div className="h-24 animate-pulse rounded-lg bg-slate-100" />}
        {isError && <p className="text-sm text-red-700">템플릿을 불러오지 못했습니다.</p>}
        {data && data.length === 0 && <EmptyState message="템플릿이 없습니다." />}
        {(data ?? []).map((t) => (
          <button key={t.templateId} type="button" onClick={() => select(String(t.templateId))}
            className={`block w-full rounded-md border px-3 py-2 text-left text-sm ${String(t.templateId) === selected ? 'border-blue-500 bg-blue-50' : 'border-slate-200 bg-white hover:bg-slate-50'}`}>
            <div className="font-medium">{t.name}</div>
            <div className="text-xs text-slate-500">
              {t.projectType === 'GOV' ? '정부' : '사내'} · {t.defaultMonths}개월 · 공정 {t.processCount}
              {t.projectType === 'GOV' && ` · 의무 일정 ${t.obligationCount}`}
              {!t.active && <span className="ml-1 rounded bg-slate-200 px-1">사용 안 함</span>}
            </div>
          </button>
        ))}
        <p className="text-xs text-slate-500">새 사업 등록 창에서 고르면 협약 시작일 기준으로 일정을 만듭니다. 템플릿을 고쳐도 이미 만든 사업은 그대로입니다.</p>
      </aside>
      <div>
        {!selected && <EmptyState message="템플릿을 고르거나 새로 만드세요. 전체 사업 탭에서 기존 사업으로 초안을 만들 수도 있습니다." />}
        {selected === 'new' && <TemplateEditor key="new" initial={null} onSaved={(id) => select(String(id))} />}
        {templateId != null && detailLoading && <div className="h-40 animate-pulse rounded-lg bg-slate-100" />}
        {templateId != null && detail && (
          <TemplateEditor key={`${detail.templateId}-${(detail.items ?? []).map((i) => i.key).join(',')}`} initial={detail}
            onSaved={(id) => select(String(id))} />
        )}
      </div>
    </div>
  )
}
