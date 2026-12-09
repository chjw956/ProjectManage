import { useState } from 'react'
import { useChangeIssueStatus, useGetIssue } from '@/api/generated/issue/issue'
import type { IssueResponse } from '@/api/generated/model'
import { FormError, Modal, ServerError, inputClass, primaryButtonClass, secondaryButtonClass } from '@/components/Modal'
import { CollabSection } from '@/features/records/CollabSection'
import { toErrorMessage } from '@/lib/api-error'
import { ISSUE_GRADE_COLOR, ISSUE_GRADE_LABEL, ISSUE_STATUS_LABEL } from '@/lib/constants'
import { formatDate } from '@/lib/date'

type Pending = { to: 'CLOSED' } | { to: 'OPEN' | 'IN_PROGRESS'; reopen: true }

/** 이슈 상세: 상태 변경(해결은 해결 내용, 재개는 사유 필수), 근거 문서, 댓글 */
export function IssueDetailModal({ projectId, issueId, canWrite, onEdit, onChanged, onClose }: {
  projectId: number; issueId: number; canWrite: boolean; onEdit: (issue: IssueResponse) => void; onChanged: () => void; onClose: () => void
}) {
  const { data: issue, isLoading, isError } = useGetIssue(projectId, issueId)
  const [pending, setPending] = useState<Pending | null>(null)
  const [text, setText] = useState('')
  const [touched, setTouched] = useState(false)
  const change = useChangeIssueStatus({ mutation: { onSuccess: () => { onChanged(); setPending(null); setText(''); setTouched(false) } } })

  const send = (to: string, extra: { resolution?: string; reason?: string } = {}) =>
    change.mutate({ projectId, issueId, data: { status: to, ...extra } })
  const confirm = () => {
    setTouched(true)
    if (!pending || !text.trim()) return
    if (pending.to === 'CLOSED') send('CLOSED', { resolution: text.trim() })
    else send(pending.to, { reason: text.trim() })
  }

  const closed = issue?.status === 'CLOSED'
  return (
    <Modal title={issue?.title ?? '이슈'} subtitle="이슈 상세" onClose={onClose} widthClass="max-w-2xl">
      {isLoading && <div className="m-6 h-24 animate-pulse rounded bg-slate-100" />}
      {isError && <p className="px-6 py-5 text-sm text-red-600">이슈를 불러오지 못했습니다.</p>}
      {issue && (
        <>
          <div className="space-y-4 px-6 py-5">
            <div className="flex flex-wrap items-center gap-2">
              <span className={`rounded-full border px-2 py-0.5 text-xs font-medium ${ISSUE_GRADE_COLOR[issue.grade ?? '']}`}>
                등급 {ISSUE_GRADE_LABEL[issue.grade ?? ''] ?? issue.grade}
              </span>
              <span className="rounded-full bg-slate-100 px-2 py-0.5 text-xs text-slate-600">{ISSUE_STATUS_LABEL[issue.status ?? '']}</span>
              {issue.overdue && <span className="rounded bg-red-50 px-1.5 py-0.5 text-xs font-medium text-red-600">기한 초과</span>}
              {canWrite && (
                <div className="ml-auto flex gap-2">
                  <button type="button" onClick={() => onEdit(issue)} className={secondaryButtonClass}>수정</button>
                  {!closed && issue.status === 'OPEN' && (
                    <button type="button" onClick={() => send('IN_PROGRESS')} className={secondaryButtonClass}>대응 시작</button>
                  )}
                  {!closed && <button type="button" onClick={() => setPending({ to: 'CLOSED' })} className={primaryButtonClass}>해결</button>}
                  {closed && <button type="button" onClick={() => setPending({ to: 'IN_PROGRESS', reopen: true })} className={secondaryButtonClass}>다시 열기</button>}
                </div>
              )}
            </div>
            <dl className="grid grid-cols-4 gap-3 text-sm">
              <div><dt className="text-xs text-slate-400">담당자</dt><dd className="text-slate-800">{issue.assignee || '미지정'}</dd></div>
              <div><dt className="text-xs text-slate-400">발생일</dt><dd className="text-slate-800">{formatDate(issue.occurredAt)}</dd></div>
              <div><dt className="text-xs text-slate-400">목표일</dt><dd className={issue.overdue ? 'font-medium text-red-600' : 'text-slate-800'}>{formatDate(issue.targetDate)}</dd></div>
              <div><dt className="text-xs text-slate-400">해결일</dt><dd className="text-slate-800">{formatDate(issue.resolvedAt)}</dd></div>
            </dl>
            {issue.response && (
              <div><h3 className="text-xs font-medium text-slate-500">대응 방안</h3><p className="mt-1 whitespace-pre-wrap text-sm text-slate-700">{issue.response}</p></div>
            )}
            {issue.resolution && (
              <div className="rounded-md bg-emerald-50 px-3 py-2">
                <h3 className="text-xs font-medium text-emerald-700">해결 내용</h3>
                <p className="mt-1 whitespace-pre-wrap text-sm text-emerald-900">{issue.resolution}</p>
              </div>
            )}
            {pending && (
              <div className="rounded-md border border-slate-200 p-3">
                <label htmlFor="issue-status-text" className="block text-sm font-medium text-gray-700">
                  {pending.to === 'CLOSED' ? '해결 내용' : '다시 여는 사유'} <span className="text-red-500">*</span>
                </label>
                <textarea id="issue-status-text" rows={2} value={text} onChange={(e) => setText(e.target.value)} className={inputClass} />
                <FormError message={touched && !text.trim() ? (pending.to === 'CLOSED' ? '해결 내용을 입력하세요' : '사유를 입력하세요') : null} />
                <div className="mt-2 flex justify-end gap-2">
                  <button type="button" onClick={() => { setPending(null); setTouched(false) }} className={secondaryButtonClass}>취소</button>
                  <button type="button" onClick={confirm} className={primaryButtonClass}>{pending.to === 'CLOSED' ? '해결로 저장' : '다시 열기'}</button>
                </div>
              </div>
            )}
          </div>
          <ServerError message={change.error ? toErrorMessage(change.error) : null} />
          <CollabSection projectId={projectId} targetType="ISSUE" targetId={issueId} attachmentTitle="근거 문서·댓글" />
        </>
      )}
    </Modal>
  )
}
