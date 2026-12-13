import { useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { useArchive, useUnarchive, useUpdateProject } from '@/api/generated/project/project'
import type { ProjectHomeResponse } from '@/api/generated/model'
import {
  FormError, Modal, ServerError, dangerButtonClass, inputClass, primaryButtonClass, secondaryButtonClass,
} from '@/components/Modal'
import { toErrorMessage } from '@/lib/api-error'

const LEVELS = [
  { value: 'NORMAL', label: '일반' }, { value: 'CONFIDENTIAL', label: '대외비' }, { value: 'SECRET', label: '기밀' },
]

function useRefreshProject(projectId: number) {
  const queryClient = useQueryClient()
  return () => queryClient.invalidateQueries({
    predicate: (q) => {
      const k = String(q.queryKey[0] ?? '')
      return k === `/api/v1/projects/${projectId}` || k.startsWith(`/api/v1/projects/${projectId}/`) || k === '/api/v1/projects'
    },
  })
}

/** 사업 정보 수정 (slice-admin.md A-6). 기간·보안등급·주관 부서가 바뀌면 사유 필수 */
export function EditProjectModal({ home, onClose }: { home: ProjectHomeResponse; onClose: () => void }) {
  const projectId = home.projectId!
  const refresh = useRefreshProject(projectId)
  const [name, setName] = useState(home.name ?? '')
  const [phase, setPhase] = useState(home.phase ?? '')
  const [summary, setSummary] = useState(home.summary ?? '')
  const [startDate, setStartDate] = useState(home.startDate ?? '')
  const [endDate, setEndDate] = useState(home.endDate ?? '')
  const [level, setLevel] = useState(home.securityLevel ?? 'NORMAL')
  const [dept, setDept] = useState(home.ownerDeptCode ?? '')
  const [reason, setReason] = useState('')
  const [touched, setTouched] = useState(false)
  const update = useUpdateProject({ mutation: { onSuccess: async () => { await refresh(); onClose() } } })

  const needsReason = startDate !== (home.startDate ?? '') || endDate !== (home.endDate ?? '')
    || level !== (home.securityLevel ?? 'NORMAL') || dept !== (home.ownerDeptCode ?? '')
  const invalid = !name.trim() || (needsReason && !reason.trim())

  const submit = () => {
    setTouched(true)
    if (invalid) return
    update.mutate({
      projectId,
      data: {
        name: name.trim(), phase, summary,
        ...(startDate ? { startDate } : { clearStartDate: true }),
        ...(endDate ? { endDate } : { clearEndDate: true }),
        securityLevel: level, ownerDeptCode: dept, ...(reason.trim() ? { reason: reason.trim() } : {}),
      },
    })
  }

  return (
    <Modal title="사업 정보 수정" subtitle={home.name} onClose={onClose}
      footer={<>
        <button type="button" onClick={onClose} className={secondaryButtonClass}>취소</button>
        <button type="button" onClick={submit} disabled={update.isPending} className={primaryButtonClass}>저장</button>
      </>}>
      <div className="space-y-3 px-6 py-4 text-xs text-slate-600">
        <label className="block">사업명<input value={name} onChange={(e) => setName(e.target.value)} className={inputClass} /></label>
        <label className="block">단계<input value={phase} onChange={(e) => setPhase(e.target.value)} className={inputClass} /></label>
        <label className="block">한 줄 요약<input value={summary} onChange={(e) => setSummary(e.target.value)} className={inputClass} /></label>
        <div className="grid grid-cols-2 gap-2">
          <label>시작일<input type="date" value={startDate} onChange={(e) => setStartDate(e.target.value)} className={inputClass} /></label>
          <label>종료일<input type="date" value={endDate} onChange={(e) => setEndDate(e.target.value)} className={inputClass} /></label>
        </div>
        <div className="grid grid-cols-2 gap-2">
          <label>보안등급
            <select value={level} onChange={(e) => setLevel(e.target.value)} className={inputClass}>
              {LEVELS.map((l) => <option key={l.value} value={l.value}>{l.label}</option>)}
            </select>
          </label>
          <label>주관 부서 코드<input value={dept} onChange={(e) => setDept(e.target.value)} className={inputClass} /></label>
        </div>
        <label className="block">변경 사유 {needsReason && <span className="text-red-600">(기간·보안등급·주관 부서 변경 시 필수)</span>}
          <textarea value={reason} onChange={(e) => setReason(e.target.value)} rows={2} className={inputClass} />
        </label>
        <FormError message={touched && invalid ? (name.trim() ? '변경 사유를 입력하세요.' : '사업명을 입력하세요.') : null} />
        <ServerError message={update.error ? toErrorMessage(update.error) : null} />
      </div>
    </Modal>
  )
}

/** 보관(종료)·보관 해제 확인 창. 사유 필수 (slice-admin.md A-2) */
export function ArchiveModal({ projectId, projectName, mode, onClose }: {
  projectId: number; projectName?: string; mode: 'archive' | 'unarchive'; onClose: () => void
}) {
  const refresh = useRefreshProject(projectId)
  const [reason, setReason] = useState('')
  const opts = { mutation: { onSuccess: async () => { await refresh(); onClose() } } }
  const archive = useArchive(opts)
  const unarchive = useUnarchive(opts)
  const m = mode === 'archive' ? archive : unarchive
  const title = mode === 'archive' ? '사업 보관(종료)' : '보관 해제'
  return (
    <Modal title={title} subtitle={projectName} onClose={onClose}
      footer={<>
        <button type="button" onClick={onClose} className={secondaryButtonClass}>취소</button>
        <button type="button" disabled={!reason.trim() || m.isPending}
          onClick={() => m.mutate({ projectId, data: { reason: reason.trim() } })}
          className={mode === 'archive' ? dangerButtonClass : primaryButtonClass}>{title}</button>
      </>}>
      <div className="space-y-3 px-6 py-4 text-sm text-slate-600">
        <p>{mode === 'archive'
          ? '보관된 사업은 모든 사람에게 읽기 전용이 되고, 대시보드·내 업무·알림에서 빠집니다. 해제는 PMO만 할 수 있습니다.'
          : '보관을 해제하면 다시 기록·수정할 수 있습니다.'}</p>
        <label className="block text-xs">사유 (필수)
          <textarea value={reason} onChange={(e) => setReason(e.target.value)} rows={2} className={inputClass} />
        </label>
        <ServerError message={m.error ? toErrorMessage(m.error) : null} />
      </div>
    </Modal>
  )
}
