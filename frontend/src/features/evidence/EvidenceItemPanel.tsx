import { useState } from 'react'
import { useChangeEvidenceStatus } from '@/api/generated/evidence/evidence'
import type { EvidenceItemResponse } from '@/api/generated/model'
import { FormError, ServerError } from '@/components/Modal'
import { AttachmentList } from '@/features/collab/AttachmentList'
import { toErrorMessage } from '@/lib/api-error'
import { formatDate } from '@/lib/date'

export type EvidencePerms = { canEdit: boolean; canWrite: boolean; canConfirm: boolean }

type Action = { to: string; label: string; reason?: string; danger?: boolean }

/** 지금 상태에서 이 사용자가 할 수 있는 이동 (서버 규칙과 같음, 실제 검사는 서버) */
function actionsOf(item: EvidenceItemResponse, p: EvidencePerms): Action[] {
  const a: Action[] = []
  switch (item.status) {
    case 'MISSING':
      if (p.canWrite && (item.fileCount ?? 0) > 0) a.push({ to: 'SUBMITTED', label: '제출' })
      if (p.canEdit) a.push({ to: 'NOT_APPLICABLE', label: '해당없음', reason: '해당없음 사유' })
      break
    case 'SUBMITTED':
      if (p.canConfirm) a.push({ to: 'CONFIRMED', label: '확인완료' })
      if (p.canEdit) a.push({ to: 'NOT_APPLICABLE', label: '해당없음', reason: '해당없음 사유' })
      break
    case 'CONFIRMED':
      if (p.canConfirm) a.push({ to: 'SUBMITTED', label: '확인 취소', reason: '확인 취소 사유', danger: true })
      break
    case 'NOT_APPLICABLE':
      if (p.canEdit) a.push({ to: 'MISSING', label: '해당없음 해제' })
      break
  }
  return a
}

/** 증빙 1건: 상태 이동 버튼(사유가 필요한 이동은 사유 입력) + 파일 링크(붙이면 제출, 모두 떼면 미제출) */
export function EvidenceItemPanel({ projectId, item, perms, onChanged }: {
  projectId: number; item: EvidenceItemResponse; perms: EvidencePerms; onChanged: () => void
}) {
  const [pending, setPending] = useState<Action | null>(null)
  const [reason, setReason] = useState('')
  const [touched, setTouched] = useState(false)
  const change = useChangeEvidenceStatus({
    mutation: { onSuccess: () => { setPending(null); setReason(''); setTouched(false); onChanged() } },
  })
  const run = (a: Action, r?: string) =>
    change.mutate({ projectId, itemId: item.evidenceItemId!, data: { status: a.to, ...(r ? { reason: r } : {}) } })
  const actions = actionsOf(item, perms)

  return (
    <div className="space-y-3">
      {item.status === 'NOT_APPLICABLE' && item.naReason && (
        <p className="text-xs text-slate-500">해당없음 사유: {item.naReason}</p>
      )}
      {item.status === 'CONFIRMED' && (
        <p className="text-xs text-emerald-700">{item.confirmedByName} 확인 · {formatDate(item.confirmedAt?.slice(0, 10))}</p>
      )}
      {item.status === 'MISSING' && perms.canWrite && (
        <p className="text-xs text-slate-500">파일 링크를 붙이면 "제출"이 됩니다.</p>
      )}
      <AttachmentList projectId={projectId} targetType="EVIDENCE" targetId={item.evidenceItemId!}
        canWrite={perms.canWrite} title="증빙 파일" onChanged={onChanged} />
      {actions.length > 0 && !pending && (
        <div className="flex flex-wrap gap-2">
          {actions.map((a) => (
            <button key={a.to} type="button" disabled={change.isPending}
              onClick={() => (a.reason ? setPending(a) : run(a))}
              className={`rounded-md border px-2.5 py-1 text-xs ${a.danger ? 'border-red-200 text-red-700 hover:bg-red-50' : 'border-slate-300 text-slate-700 hover:bg-slate-50'}`}>
              {a.label}
            </button>
          ))}
        </div>
      )}
      {pending && (
        <div className="space-y-2 rounded-md border border-slate-200 p-3">
          <label htmlFor={`ev-reason-${item.evidenceItemId}`} className="block text-xs font-medium text-slate-700">
            {pending.reason} <span className="text-red-500">*</span>
          </label>
          <textarea id={`ev-reason-${item.evidenceItemId}`} rows={2} value={reason} onChange={(e) => setReason(e.target.value)}
            className="w-full rounded-md border border-slate-300 px-2 py-1 text-sm" />
          <FormError message={touched && !reason.trim() ? `${pending.reason}를 입력하세요` : null} />
          <div className="flex justify-end gap-2">
            <button type="button" onClick={() => { setPending(null); setTouched(false) }} className="text-xs text-slate-500">취소</button>
            <button type="button" disabled={change.isPending}
              onClick={() => { setTouched(true); if (reason.trim()) run(pending, reason.trim()) }}
              className="rounded-md bg-blue-600 px-3 py-1 text-xs text-white">{pending.label}</button>
          </div>
        </div>
      )}
      <ServerError message={change.error ? toErrorMessage(change.error) : null} />
    </div>
  )
}
