import { useState } from 'react'
import { useChangeStatus, useUpdateTask } from '@/api/generated/task'
import type { Card } from '@/api/generated/model'
import { Badge } from '@/components/Badge'
import { Modal, ServerError } from '@/components/Modal'
import { toErrorMessage } from '@/lib/api-error'
import { CARD_STATUSES, PRIORITY_LABEL, TASK_STATUS_LABEL } from '@/lib/constants'
import { displayDDay, formatDate } from '@/lib/date'
import { useInvalidateWbs } from '@/features/gantt/useInvalidateWbs'
import { AttachmentList } from './AttachmentList'
import { CommentThread } from './CommentThread'
import { RollbackReasonModal } from './RollbackReasonModal'
import { WatchToggle } from './WatchToggle'
import { useProjectAccess } from './useProjectAccess'

const order = (s?: string) => CARD_STATUSES.indexOf((s ?? 'PENDING') as (typeof CARD_STATUSES)[number])

/** 업무 카드 상세: 상태·우선순위, 관찰, 첨부, 댓글 (slice-collab-work §B, §C) */
export function CardDetailModal({ projectId, card, onClose }: { projectId: number; card: Card; onClose: () => void }) {
  const { me, members, canWrite } = useProjectAccess(projectId)
  const invalidate = useInvalidateWbs(projectId)
  const [status, setStatus] = useState(card.status ?? 'PENDING')
  const [priority, setPriority] = useState(card.priority ?? '')
  const [rollbackTo, setRollbackTo] = useState<string | null>(null)
  const change = useChangeStatus({ mutation: { onSuccess: invalidate } })
  const update = useUpdateTask({ mutation: { onSuccess: invalidate } })

  const moveTo = (to: string, reason?: string) => {
    change.mutate(
      { projectId, taskId: card.taskId!, data: { newStatus: to, ...(reason ? { reason } : {}) } },
      { onSuccess: () => setStatus(to) },
    )
  }
  const onPickStatus = (to: string) => {
    if (to === status) return
    if (order(to) < order(status)) setRollbackTo(to)
    else moveTo(to)
  }

  return (
    <Modal title={card.name} subtitle={card.processName ? `업무 카드 · ${card.processName}` : '업무 카드'}
      onClose={onClose} widthClass="max-w-2xl">
      <div className="space-y-5 px-6 py-5">
        <dl className="grid grid-cols-2 gap-x-6 gap-y-3 text-sm">
          <div>
            <dt className="text-xs text-slate-400">상태</dt>
            <dd className="mt-1 flex items-center gap-2">
              {canWrite ? (
                <select aria-label="상태" value={status} onChange={(e) => onPickStatus(e.target.value)}
                  className="rounded-md border border-slate-300 px-2 py-1 text-sm">
                  {CARD_STATUSES.map((s) => <option key={s} value={s}>{TASK_STATUS_LABEL[s]}</option>)}
                </select>
              ) : <Badge status={status} />}
              {card.delayed && <Badge status={status} delayed />}
            </dd>
          </div>
          <div>
            <dt className="text-xs text-slate-400">우선순위</dt>
            <dd className="mt-1">
              {canWrite ? (
                <select aria-label="우선순위" value={priority}
                  onChange={(e) => {
                    setPriority(e.target.value)
                    update.mutate({ projectId, taskId: card.taskId!, data: { priority: e.target.value } })
                  }}
                  className="rounded-md border border-slate-300 px-2 py-1 text-sm">
                  <option value="">없음</option>
                  {Object.entries(PRIORITY_LABEL).map(([k, v]) => <option key={k} value={k}>{v}</option>)}
                </select>
              ) : (PRIORITY_LABEL[priority] ?? '없음')}
            </dd>
          </div>
          <div>
            <dt className="text-xs text-slate-400">담당자</dt>
            <dd className="mt-1 text-slate-800">{card.assignee || '미지정'}</dd>
          </div>
          <div>
            <dt className="text-xs text-slate-400">마감 (계획 종료일)</dt>
            <dd className="mt-1 text-slate-800">
              {formatDate(card.plannedEnd)}
              {card.dDay != null && (
                <span className={`ml-2 text-xs font-semibold ${card.delayed ? 'text-red-600' : 'text-blue-600'}`}>
                  {displayDDay(card.dDay)}
                </span>
              )}
            </dd>
          </div>
        </dl>
        <p className="text-xs text-slate-400">담당자·마감일은 WBS 화면의 정보 수정·일정 변경에서 사유와 함께 바꿉니다.</p>

        <div className="flex justify-end">
          <WatchToggle projectId={projectId} targetType="TASK" targetId={card.taskId!} meUserId={me?.userId} />
        </div>
        <AttachmentList projectId={projectId} targetType="TASK" targetId={card.taskId!} canWrite={canWrite} />
        <CommentThread projectId={projectId} targetType="TASK" targetId={card.taskId!} members={members} meUserId={me?.userId} />
        <ServerError message={change.error ? toErrorMessage(change.error) : update.error ? toErrorMessage(update.error) : null} />
      </div>

      {rollbackTo && (
        <RollbackReasonModal cardName={card.name ?? ''} from={status} to={rollbackTo}
          onCancel={() => setRollbackTo(null)}
          onConfirm={(reason) => { moveTo(rollbackTo, reason); setRollbackTo(null) }} />
      )}
    </Modal>
  )
}
