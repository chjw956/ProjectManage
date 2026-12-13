import { useState } from 'react'
import { useAddDefaultEvidence, useGetEvidence } from '@/api/generated/evidence/evidence'
import { useMe } from '@/api/generated/me/me'
import { Modal, ServerError, secondaryButtonClass } from '@/components/Modal'
import { toErrorMessage } from '@/lib/api-error'
import { EVIDENCE_STATUS_LABEL, EVIDENCE_TARGET_LABEL } from '@/lib/constants'
import { formatDate } from '@/lib/date'
import { EvidenceItemPanel } from './EvidenceItemPanel'
import { EvidenceStatusBadge } from './EvidenceStatusBadge'
import { EvidenceTypesModal } from './EvidenceTypesModal'
import { useEvidenceRefresh } from './useEvidenceRefresh'

/**
 * 정부사업 화면의 증빙 탭 (slice-evidence.md §E·§F): 요약, 비목별 누락, 증빙 목록(필터는 URL), 정산용 CSV.
 * 누락·집계는 서버 계산 값을 그대로 보여 준다.
 */
export function EvidenceTab({ projectId, params, setParam }: {
  projectId: number; params: URLSearchParams; setParam: (k: string, v: string | null) => void
}) {
  const { data, isLoading, isError, error } = useGetEvidence(projectId)
  const { data: me } = useMe()
  const refresh = useEvidenceRefresh(projectId)
  const defaults = useAddDefaultEvidence({ mutation: { onSuccess: () => void refresh() } })
  const [typesOpen, setTypesOpen] = useState(false)
  const filter = params.get('ev') ?? ''
  const openId = params.get('evidence') ? Number(params.get('evidence')) : null

  if (isLoading) return <div className="h-40 animate-pulse rounded-xl bg-slate-100" />
  if (isError) return <p className="text-sm text-red-600">{toErrorMessage(error, '증빙 현황을 불러오지 못했습니다.')}</p>
  if (!data) return null

  const s = data.summary
  const items = (data.items ?? []).filter((i) => (filter === 'missing' ? i.missing : filter ? i.status === filter : true))
  const open = (data.items ?? []).find((i) => i.evidenceItemId === openId)
  const card = (label: string, value: number | undefined, key: string, tone = 'text-slate-900') => (
    <button type="button" aria-pressed={filter === key} onClick={() => setParam('ev', filter === key ? null : key)}
      className={`rounded-xl border bg-white p-4 text-left ${filter === key ? 'border-blue-500 ring-1 ring-blue-500' : 'border-slate-200'}`}>
      <p className="text-xs text-slate-500">{label}</p>
      <p className={`mt-1 text-2xl font-bold ${tone}`}>{value ?? 0}건</p>
    </button>
  )

  return (
    <>
      <div className="flex flex-wrap items-center gap-2">
        <p className="mr-auto text-xs text-slate-500">
          누락 = 미제출인데 집행이 끝났거나(실집행 있음), 의무 일정이 완료·기한 초과된 증빙. 파일 링크를 붙이면 제출이 됩니다.
        </p>
        {me?.roles?.includes('PMO') && (
          <button type="button" onClick={() => setTypesOpen(true)} className={secondaryButtonClass}>유형 관리</button>
        )}
        {data.canEdit && (
          <button type="button" disabled={defaults.isPending} onClick={() => defaults.mutate({ projectId, data: {} })}
            className={secondaryButtonClass}>기본 증빙 넣기</button>
        )}
        {data.canExport && (
          <a href={`/api/v1/projects/${projectId}/evidence/export`} download className={secondaryButtonClass}>정산용 CSV 내려받기</a>
        )}
      </div>
      {defaults.data && <p role="status" className="text-xs text-slate-600">기본 증빙 {defaults.data.added}건을 넣었습니다.</p>}
      <ServerError message={defaults.error ? toErrorMessage(defaults.error) : null} />

      <div className="grid gap-3 sm:grid-cols-4">
        {card('누락', s?.missing, 'missing', (s?.missing ?? 0) > 0 ? 'text-red-600' : 'text-slate-900')}
        {card('확인 대기 (제출)', s?.submitted, 'SUBMITTED', 'text-blue-700')}
        {card('확인완료', s?.confirmed, 'CONFIRMED', 'text-emerald-700')}
        {card('해당없음', s?.notApplicable, 'NOT_APPLICABLE')}
      </div>

      {(data.byLine ?? []).length > 0 && (
        <section aria-label="비목별 누락" className="rounded-xl border border-slate-200 bg-white p-4">
          <h2 className="mb-2 text-sm font-semibold text-slate-800">비목별 누락 (집행 항목)</h2>
          <ul className="flex flex-wrap gap-2 text-sm">
            {(data.byLine ?? []).map((l) => (
              <li key={l.lineId ?? 'none'} className="rounded-full bg-red-50 px-3 py-1 text-red-700">
                {l.lineName} <strong>{l.missing}</strong>
              </li>
            ))}
            {(s?.obligationMissing ?? 0) > 0 && (
              <li className="rounded-full bg-red-50 px-3 py-1 text-red-700">의무 일정 <strong>{s?.obligationMissing}</strong></li>
            )}
          </ul>
        </section>
      )}

      <div className="flex items-center gap-2 text-sm text-slate-600">
        <span>{items.length} / {data.items?.length ?? 0}건</span>
        {filter && (
          <button type="button" onClick={() => setParam('ev', null)} className="text-xs text-blue-600 hover:underline">
            필터 해제 ({filter === 'missing' ? '누락' : EVIDENCE_STATUS_LABEL[filter]})
          </button>
        )}
      </div>
      {items.length === 0 ? (
        <p className="rounded-xl border border-dashed border-slate-300 py-12 text-center text-sm text-slate-400">
          {(data.items ?? []).length === 0 ? '등록된 증빙이 없습니다. "기본 증빙 넣기"로 집행 항목·의무 일정의 기본 증빙을 넣을 수 있습니다.' : '조건에 맞는 증빙이 없습니다.'}
        </p>
      ) : (
        <div className="overflow-x-auto rounded-xl border border-slate-200 bg-white">
          <table className="w-full text-sm">
            <thead className="bg-slate-50 text-xs text-slate-600">
              <tr>
                <th className="px-4 py-2.5 text-left">대상 일자</th><th className="px-4 py-2.5 text-left">대상</th>
                <th className="px-4 py-2.5 text-left">비목</th><th className="px-4 py-2.5 text-left">증빙 유형</th>
                <th className="px-4 py-2.5 text-left">상태</th><th className="px-4 py-2.5 text-right">파일</th>
              </tr>
            </thead>
            <tbody>
              {items.map((i) => (
                <tr key={i.evidenceItemId} className={`border-t border-slate-100 ${i.missing ? 'bg-red-50/40' : ''}`}>
                  <td className="px-4 py-3">{formatDate(i.targetDate)}</td>
                  <td className="px-4 py-3">
                    <span className="mr-1 text-xs text-slate-400">{EVIDENCE_TARGET_LABEL[i.targetType ?? '']}</span>{i.targetName}
                  </td>
                  <td className="px-4 py-3 text-slate-600">{i.targetType === 'PAYMENT' ? (i.budgetLineName ?? '미연결') : ''}</td>
                  <td className="px-4 py-3">
                    <button type="button" onClick={() => setParam('evidence', String(i.evidenceItemId))}
                      className="font-medium text-slate-900 hover:text-blue-600 hover:underline">{i.typeName}</button>
                  </td>
                  <td className="px-4 py-3"><EvidenceStatusBadge item={i} /></td>
                  <td className="px-4 py-3 text-right">{i.fileCount}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      {open && (
        <Modal title={`${open.typeName}`} subtitle={`${EVIDENCE_TARGET_LABEL[open.targetType ?? '']} · ${open.targetName}`}
          onClose={() => setParam('evidence', null)}>
          <div className="space-y-3 px-6 py-4">
            <EvidenceStatusBadge item={open} />
            <EvidenceItemPanel projectId={projectId} item={open}
              perms={{ canEdit: !!data.canEdit, canWrite: !!data.canWrite, canConfirm: !!data.canConfirm }}
              onChanged={() => void refresh()} />
          </div>
        </Modal>
      )}
      {typesOpen && <EvidenceTypesModal onClose={() => setTypesOpen(false)} />}
    </>
  )
}
