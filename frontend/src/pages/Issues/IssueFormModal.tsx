import { useState } from 'react'
import { useCreateIssue, useUpdateIssue } from '@/api/generated/issue/issue'
import type { IssueResponse, MemberResponse } from '@/api/generated/model'
import { FormError, Modal, ServerError, inputClass, primaryButtonClass, secondaryButtonClass } from '@/components/Modal'
import { toErrorMessage } from '@/lib/api-error'
import { ISSUE_GRADE_LABEL } from '@/lib/constants'

/** 이슈 등록·수정. 담당 변경·해제는 사유 필수(첫 배정은 사유 없음, D-5) */
export function IssueFormModal({ projectId, issue, members, onClose, onSaved }: {
  projectId: number; issue?: IssueResponse; members: MemberResponse[]; onClose: () => void; onSaved: () => void
}) {
  const editing = issue != null
  const [title, setTitle] = useState(issue?.title ?? '')
  const [grade, setGrade] = useState(issue?.grade ?? 'MID')
  const [assigneeUserId, setAssigneeUserId] = useState(issue?.assigneeUserId != null ? String(issue.assigneeUserId) : '')
  const [targetDate, setTargetDate] = useState(issue?.targetDate ?? '')
  const [response, setResponse] = useState(issue?.response ?? '')
  const [reason, setReason] = useState('')
  const [touched, setTouched] = useState(false)
  const create = useCreateIssue({ mutation: { onSuccess: () => { onSaved(); onClose() } } })
  const update = useUpdateIssue({ mutation: { onSuccess: () => { onSaved(); onClose() } } })

  const hadAssignee = !!(issue?.assigneeUserId != null || issue?.assignee)
  const assigneeChanged = editing && assigneeUserId !== (issue?.assigneeUserId != null ? String(issue.assigneeUserId) : '')
    && !(issue?.assigneeUserId == null && !assigneeUserId)
  const needReason = editing && hadAssignee && assigneeChanged

  const submit = () => {
    setTouched(true)
    if (!title.trim() || (needReason && !reason.trim())) return
    if (!editing) {
      create.mutate({ projectId, data: {
        title: title.trim(), grade,
        ...(assigneeUserId ? { assigneeUserId: Number(assigneeUserId) } : {}),
        ...(targetDate ? { targetDate } : {}),
        ...(response.trim() ? { response: response.trim() } : {}),
      } })
      return
    }
    update.mutate({ projectId, issueId: issue.issueId!, data: {
      title: title.trim(), grade, response,
      ...(targetDate ? { targetDate } : { clearTargetDate: true }),
      ...(assigneeChanged ? (assigneeUserId ? { assigneeUserId: Number(assigneeUserId) } : { assignee: '' }) : {}),
      ...(reason.trim() ? { reason: reason.trim() } : {}),
    } })
  }
  const error = create.error ?? update.error

  return (
    <Modal title={editing ? '이슈 수정' : '이슈 등록'} onClose={onClose} widthClass="max-w-xl"
      footer={<>
        <button type="button" onClick={onClose} className={secondaryButtonClass}>취소</button>
        <button type="button" onClick={submit} disabled={create.isPending || update.isPending} className={primaryButtonClass}>
          {editing ? '저장' : '등록'}
        </button>
      </>}>
      <div className="space-y-4 px-6 py-5">
        <div>
          <label htmlFor="issue-title" className="block text-sm font-medium text-gray-700">이슈명 <span className="text-red-500">*</span></label>
          <input id="issue-title" value={title} onChange={(e) => setTitle(e.target.value)} className={inputClass} />
          <FormError message={touched && !title.trim() ? '이슈명을 입력하세요' : null} />
        </div>
        <div className="grid grid-cols-3 gap-3">
          <div>
            <label htmlFor="issue-grade" className="block text-sm font-medium text-gray-700">등급</label>
            <select id="issue-grade" value={grade} onChange={(e) => setGrade(e.target.value)} className={inputClass}>
              {Object.entries(ISSUE_GRADE_LABEL).map(([k, v]) => <option key={k} value={k}>{v}</option>)}
            </select>
          </div>
          <div>
            <label htmlFor="issue-assignee" className="block text-sm font-medium text-gray-700">담당자</label>
            <select id="issue-assignee" value={assigneeUserId} onChange={(e) => setAssigneeUserId(e.target.value)} className={inputClass}>
              <option value="">{issue?.assignee && issue.assigneeUserId == null ? `${issue.assignee} (외부)` : '미지정'}</option>
              {members.map((m) => <option key={m.userId} value={String(m.userId)}>{m.displayName}</option>)}
            </select>
          </div>
          <div>
            <label htmlFor="issue-target" className="block text-sm font-medium text-gray-700">목표 해결일</label>
            <input id="issue-target" type="date" value={targetDate} onChange={(e) => setTargetDate(e.target.value)} className={inputClass} />
          </div>
        </div>
        <div>
          <label htmlFor="issue-response" className="block text-sm font-medium text-gray-700">대응 방안</label>
          <textarea id="issue-response" rows={3} value={response} onChange={(e) => setResponse(e.target.value)} className={inputClass} />
        </div>
        {needReason && (
          <div>
            <label htmlFor="issue-reason" className="block text-sm font-medium text-gray-700">담당 변경 사유 <span className="text-red-500">*</span></label>
            <input id="issue-reason" value={reason} onChange={(e) => setReason(e.target.value)} className={inputClass} />
            <FormError message={touched && !reason.trim() ? '담당 변경 사유를 입력하세요' : null} />
          </div>
        )}
        {editing && <p className="text-xs text-slate-500">등급·목표일·담당 변경은 타임라인에 남습니다.</p>}
      </div>
      <ServerError message={error ? toErrorMessage(error) : null} />
    </Modal>
  )
}
