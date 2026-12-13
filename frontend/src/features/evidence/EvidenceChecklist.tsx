import { useState } from 'react'
import {
  useAddDefaultEvidence, useAddEvidence, useGetEvidence, useListEvidenceTypes, useRemoveEvidence,
} from '@/api/generated/evidence/evidence'
import { ServerError } from '@/components/Modal'
import { toErrorMessage } from '@/lib/api-error'
import { EvidenceItemPanel } from './EvidenceItemPanel'
import { EvidenceStatusBadge } from './EvidenceStatusBadge'
import { useEvidenceRefresh } from './useEvidenceRefresh'

/**
 * 집행 항목·의무 일정 상세의 증빙 체크리스트 (정부사업). 항목을 누르면 파일·상태 이동이 펼쳐진다.
 * PM은 유형을 더하고 빼고, 기본 증빙을 넣는다.
 */
export function EvidenceChecklist({ projectId, targetType, targetId }: {
  projectId: number; targetType: 'PAYMENT' | 'OBLIGATION'; targetId: number
}) {
  const params = { targetType, targetId }
  const { data, isLoading, isError, error } = useGetEvidence(projectId, params)
  const canEdit = !!data?.canEdit
  const { data: types } = useListEvidenceTypes(undefined, { query: { enabled: canEdit } })
  const refresh = useEvidenceRefresh(projectId)
  const [openId, setOpenId] = useState<number | null>(null)
  const [typeId, setTypeId] = useState('')
  const add = useAddEvidence({ mutation: { onSuccess: () => { setTypeId(''); void refresh() } } })
  const defaults = useAddDefaultEvidence({ mutation: { onSuccess: () => void refresh() } })
  const remove = useRemoveEvidence({ mutation: { onSuccess: () => void refresh() } })

  if (isLoading) return <div className="mx-6 h-16 animate-pulse rounded bg-slate-100" />
  if (isError) return <p className="px-6 text-sm text-red-600">{toErrorMessage(error, '증빙 체크리스트를 불러오지 못했습니다.')}</p>
  const items = data?.items ?? []
  const present = new Set(items.map((i) => i.evidenceTypeId))
  const addable = (types ?? []).filter((t) => !present.has(t.evidenceTypeId))
  const perms = { canEdit, canWrite: !!data?.canWrite, canConfirm: !!data?.canConfirm }

  return (
    <section aria-label="증빙 체크리스트" className="space-y-2 border-t border-slate-100 px-6 py-4">
      <div className="flex items-center gap-2">
        <h3 className="mr-auto text-sm font-semibold text-slate-800">증빙 체크리스트 ({items.length})</h3>
        {canEdit && (
          <button type="button" onClick={() => defaults.mutate({ projectId, data: params })} disabled={defaults.isPending}
            className="text-xs text-blue-600 hover:underline">기본 증빙 넣기</button>
        )}
      </div>
      {items.length === 0 && <p className="text-xs text-slate-400">필요한 증빙이 등록되지 않았습니다.</p>}
      <ul className="divide-y divide-slate-100 rounded-md border border-slate-200">
        {items.map((i) => (
          <li key={i.evidenceItemId}>
            <div className="flex items-center gap-2 px-3 py-2 text-sm">
              <button type="button" aria-expanded={openId === i.evidenceItemId}
                onClick={() => setOpenId(openId === i.evidenceItemId ? null : i.evidenceItemId!)}
                className="mr-auto font-medium text-slate-800 hover:text-blue-600">{i.typeName}</button>
              <span className="text-xs text-slate-400">파일 {i.fileCount}</span>
              <EvidenceStatusBadge item={i} />
              {canEdit && i.status !== 'CONFIRMED' && (
                <button type="button" aria-label={`${i.typeName} 빼기`}
                  onClick={() => remove.mutate({ projectId, itemId: i.evidenceItemId! })}
                  className="text-xs text-slate-400 hover:text-red-600">빼기</button>
              )}
            </div>
            {openId === i.evidenceItemId && (
              <div className="bg-slate-50/60 px-3 py-3">
                <EvidenceItemPanel projectId={projectId} item={i} perms={perms} onChanged={() => void refresh()} />
              </div>
            )}
          </li>
        ))}
      </ul>
      {canEdit && addable.length > 0 && (
        <div className="flex items-center gap-2">
          <select aria-label="추가할 증빙 유형" value={typeId} onChange={(e) => setTypeId(e.target.value)}
            className="rounded-md border border-slate-300 px-2 py-1 text-xs">
            <option value="">증빙 유형 선택</option>
            {addable.map((t) => <option key={t.evidenceTypeId} value={t.evidenceTypeId}>{t.name}</option>)}
          </select>
          <button type="button" disabled={!typeId || add.isPending}
            onClick={() => add.mutate({ projectId, data: { targetType, targetId, evidenceTypeId: Number(typeId) } })}
            className="rounded-md border border-slate-300 px-2 py-1 text-xs text-slate-700 disabled:opacity-40">+ 추가</button>
        </div>
      )}
      <ServerError message={[add.error, defaults.error, remove.error].map((e) => (e ? toErrorMessage(e) : null)).find(Boolean) ?? null} />
    </section>
  )
}
