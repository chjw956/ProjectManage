import { useMemo, useState } from 'react'
import { useParams, useSearchParams } from 'react-router-dom'
import { useGetBoard } from '@/api/generated/board/board'
import { useChangeStatus } from '@/api/generated/task'
import type { Card } from '@/api/generated/model'
import { ServerError } from '@/components/Modal'
import { CardDetailModal } from '@/features/collab/CardDetailModal'
import { RollbackReasonModal } from '@/features/collab/RollbackReasonModal'
import { useProjectAccess } from '@/features/collab/useProjectAccess'
import { useInvalidateWbs } from '@/features/gantt/useInvalidateWbs'
import { toErrorMessage } from '@/lib/api-error'
import { CARD_STATUSES, PRIORITY_COLOR, PRIORITY_LABEL, TASK_STATUS_LABEL } from '@/lib/constants'
import { displayDDay } from '@/lib/date'

const order = (s?: string) => CARD_STATUSES.indexOf((s ?? 'PENDING') as (typeof CARD_STATUSES)[number])

const COLUMN_STYLE: Record<string, string> = {
  PENDING: 'border-t-slate-300',
  IN_PROGRESS: 'border-t-blue-400',
  REVIEW: 'border-t-violet-400',
  DONE: 'border-t-emerald-400',
}

/** 필터는 URL 쿼리에 둔다 (링크를 공유하면 같은 화면, frontend 규칙) */
function useBoardFilters() {
  const [params, setParams] = useSearchParams()
  const get = (k: string) => params.get(k) ?? ''
  const set = (k: string, v: string) => {
    const next = new URLSearchParams(params)
    if (v) next.set(k, v)
    else next.delete(k)
    setParams(next, { replace: true })
  }
  return {
    assignee: get('assignee'), due: get('due'), priority: get('priority'), process: get('process'),
    all: params.get('all') === '1',
    set,
  }
}

function BoardCard({ card, canWrite, onOpen, onPick, onDragStart }: {
  card: Card; canWrite: boolean; onOpen: () => void; onPick: (to: string) => void; onDragStart: () => void
}) {
  return (
    <li
      draggable={canWrite}
      onDragStart={onDragStart}
      data-testid={`card-${card.taskId}`}
      className="rounded-lg border border-slate-200 bg-white p-3 shadow-sm hover:shadow"
    >
      <div className="flex items-start justify-between gap-2">
        <button type="button" onClick={onOpen} className="text-left text-sm font-medium text-slate-800 hover:text-blue-600 hover:underline">
          {card.name}
        </button>
        {card.priority && (
          <span className={`shrink-0 rounded border px-1.5 text-[10px] font-medium ${PRIORITY_COLOR[card.priority]}`}>
            {PRIORITY_LABEL[card.priority]}
          </span>
        )}
      </div>
      {card.processName && <p className="mt-0.5 text-xs text-slate-400">{card.processName}</p>}
      <div className="mt-2 flex items-center gap-2 text-xs text-slate-500">
        <span className="truncate">{card.assignee || '미지정'}</span>
        {card.dDay != null && (
          <span className={`ml-auto shrink-0 font-semibold ${card.delayed ? 'text-red-600' : 'text-slate-500'}`}>
            {card.delayed ? '지연 ' : ''}{displayDDay(card.dDay)}
          </span>
        )}
      </div>
      <div className="mt-2 flex items-center gap-3 text-[11px] text-slate-400">
        {(card.commentCount ?? 0) > 0 && <span aria-label={`댓글 ${card.commentCount}개`}>💬 {card.commentCount}</span>}
        {(card.attachmentCount ?? 0) > 0 && <span aria-label={`첨부 ${card.attachmentCount}개`}>📎 {card.attachmentCount}</span>}
        {canWrite && (
          <select
            aria-label={`${card.name} 상태 바꾸기`}
            value={card.status}
            onChange={(e) => onPick(e.target.value)}
            className="ml-auto rounded border border-slate-200 bg-white px-1 py-0.5 text-[11px] text-slate-600"
          >
            {CARD_STATUSES.map((s) => <option key={s} value={s}>{TASK_STATUS_LABEL[s]}</option>)}
          </select>
        )}
      </div>
    </li>
  )
}

/** 칸반 보드 (slice-collab-work §B). 드래그 또는 카드의 "상태 바꾸기"로 이동, 되돌림은 사유 필수 */
export function BoardPage() {
  const { projectId: pid } = useParams<{ projectId: string }>()
  const projectId = Number(pid)
  const f = useBoardFilters()
  const { me, members, canWrite } = useProjectAccess(projectId)
  const { data, isLoading, isError, error } = useGetBoard(projectId, { includeAllDone: f.all })
  const invalidate = useInvalidateWbs(projectId)
  const change = useChangeStatus({ mutation: { onSuccess: invalidate } })

  const [dragging, setDragging] = useState<Card | null>(null)
  const [rollback, setRollback] = useState<{ card: Card; to: string } | null>(null)
  const [openId, setOpenId] = useState<number | null>(null)

  const cards = useMemo(() => (data?.cards ?? []).filter((c) => {
    if (f.assignee === 'me' && c.assigneeUserId !== me?.userId) return false
    if (f.assignee === 'none' && (c.assigneeUserId != null || c.assignee)) return false
    if (f.assignee && !['me', 'none'].includes(f.assignee) && String(c.assigneeUserId) !== f.assignee) return false
    if (f.due === 'delayed' && !c.delayed) return false
    if (f.due === 'week' && !(c.delayed || (c.dDay != null && c.dDay <= 0 && c.dDay >= -7))) return false
    if (f.priority && c.priority !== f.priority) return false
    if (f.process && String(c.processId ?? '') !== f.process) return false
    return true
  }), [data, f.assignee, f.due, f.priority, f.process, me?.userId])

  const processes = useMemo(() => {
    const m = new Map<number, string>()
    ;(data?.cards ?? []).forEach((c) => { if (c.processId != null) m.set(c.processId, c.processName ?? '') })
    return [...m.entries()]
  }, [data])

  const move = (card: Card, to: string) => {
    if (to === card.status) return
    if (order(to) < order(card.status)) setRollback({ card, to })
    else change.mutate({ projectId, taskId: card.taskId!, data: { newStatus: to } })
  }

  const openCard = (data?.cards ?? []).find((c) => c.taskId === openId)

  return (
    <div className="flex min-h-0 flex-1 flex-col p-6">
      <div className="mb-4 flex flex-wrap items-end gap-3">
        <div className="mr-auto">
          <h1 className="text-xl font-bold text-slate-900">칸반 보드</h1>
          <p className="mt-1 text-xs text-slate-500">정방향 이동은 바로 저장되고, 되돌릴 때만 사유를 받습니다. WBS·간트와 같은 데이터입니다.</p>
        </div>
        <select aria-label="담당자 필터" value={f.assignee} onChange={(e) => f.set('assignee', e.target.value)}
          className="rounded-md border border-slate-300 px-2 py-1 text-sm">
          <option value="">담당 전체</option>
          <option value="me">내 업무</option>
          <option value="none">미지정</option>
          {members.map((m) => <option key={m.userId} value={String(m.userId)}>{m.displayName}</option>)}
        </select>
        <select aria-label="마감 필터" value={f.due} onChange={(e) => f.set('due', e.target.value)}
          className="rounded-md border border-slate-300 px-2 py-1 text-sm">
          <option value="">마감 전체</option>
          <option value="delayed">지연</option>
          <option value="week">7일 이내·지연</option>
        </select>
        <select aria-label="우선순위 필터" value={f.priority} onChange={(e) => f.set('priority', e.target.value)}
          className="rounded-md border border-slate-300 px-2 py-1 text-sm">
          <option value="">우선순위 전체</option>
          {Object.entries(PRIORITY_LABEL).map(([k, v]) => <option key={k} value={k}>{v}</option>)}
        </select>
        <select aria-label="공정 필터" value={f.process} onChange={(e) => f.set('process', e.target.value)}
          className="rounded-md border border-slate-300 px-2 py-1 text-sm">
          <option value="">공정 전체</option>
          {processes.map(([id, name]) => <option key={id} value={String(id)}>{name}</option>)}
        </select>
      </div>

      {isLoading && <div className="h-64 animate-pulse rounded-xl bg-slate-100" />}
      {isError && <p className="text-sm text-red-600">{toErrorMessage(error, '보드를 불러오지 못했습니다.')}</p>}

      {data && (
        <div className="grid min-h-0 flex-1 grid-cols-4 gap-4">
          {CARD_STATUSES.map((s) => {
            const col = cards.filter((c) => c.status === s)
            return (
              <section
                key={s}
                aria-label={`${TASK_STATUS_LABEL[s]} 열`}
                onDragOver={(e) => { if (canWrite) e.preventDefault() }}
                onDrop={(e) => {
                  e.preventDefault()
                  if (dragging) move(dragging, s)
                  setDragging(null)
                }}
                className={`flex min-h-[200px] flex-col rounded-xl border border-t-4 border-slate-200 bg-slate-50 ${COLUMN_STYLE[s]}`}
              >
                <h2 className="flex items-center gap-2 px-3 py-2 text-sm font-semibold text-slate-700">
                  {TASK_STATUS_LABEL[s]}
                  <span className="rounded-full bg-white px-2 text-xs text-slate-500">{col.length}</span>
                </h2>
                <ul className="flex-1 space-y-2 overflow-y-auto px-3 pb-3">
                  {col.map((c) => (
                    <BoardCard key={c.taskId} card={c} canWrite={canWrite}
                      onOpen={() => setOpenId(c.taskId!)} onPick={(to) => move(c, to)} onDragStart={() => setDragging(c)} />
                  ))}
                  {col.length === 0 && <li className="py-6 text-center text-xs text-slate-400">카드 없음</li>}
                </ul>
                {s === 'DONE' && (data.doneHidden ?? 0) > 0 && !f.all && (
                  <button type="button" onClick={() => f.set('all', '1')}
                    className="border-t border-slate-200 px-3 py-2 text-left text-xs text-slate-500 hover:text-slate-800">
                    14일보다 오래된 완료 {data.doneHidden}건 보기
                  </button>
                )}
              </section>
            )
          })}
        </div>
      )}

      <ServerError message={change.error ? toErrorMessage(change.error) : null} />

      {rollback && (
        <RollbackReasonModal cardName={rollback.card.name ?? ''} from={rollback.card.status ?? ''} to={rollback.to}
          onCancel={() => setRollback(null)}
          onConfirm={(reason) => {
            change.mutate({ projectId, taskId: rollback.card.taskId!, data: { newStatus: rollback.to, reason } })
            setRollback(null)
          }} />
      )}
      {openCard && <CardDetailModal projectId={projectId} card={openCard} onClose={() => setOpenId(null)} />}
    </div>
  )
}
