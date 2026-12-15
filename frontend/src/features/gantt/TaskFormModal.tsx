import { zodResolver } from '@hookform/resolvers/zod'
import { useMemo } from 'react'
import { useForm, useWatch } from 'react-hook-form'
import { z } from 'zod'
import { useListMembers } from '@/api/generated/member/member'
import { useCreateProcess, useCreateSubTask, useUpdateTask } from '@/api/generated/task'
import {
  FormError, Modal, ServerError, inputClass, primaryButtonClass, secondaryButtonClass,
} from '@/components/Modal'
import { toErrorMessage } from '@/lib/api-error'
import { useInvalidateWbs } from './useInvalidateWbs'
import { affiliationText } from '../../lib/affiliation'

interface EditTarget {
  taskId: number
  name: string
  dept?: string | null
  assignee?: string | null
  /** 사용자로 지정된 담당자 (외부 인력·이전 데이터는 없음) */
  assigneeUserId?: number | null
}

export type TaskFormMode =
  | { type: 'create-process' }
  | { type: 'create-subtask'; parentId: number; parentName: string }
  | { type: 'edit'; kind: 'process' | 'task'; target: EditTarget }

interface TaskFormModalProps {
  projectId: number
  mode: TaskFormMode
  onClose: () => void
}

const norm = (s?: string | null) => (s ?? '').trim()

/**
 * 공정·세부 Task 추가 / 기본 정보(이름·부서·담당자) 수정 창.
 * Task 수정에서는 담당자를 사업 참여자 중에서 고를 수 있다(외부 인력은 직접 입력).
 * 첫 배정(미지정 → 담당자)은 사유 없이, 담당 변경·해제는 사유 필수 (결정 D-5).
 */
export function TaskFormModal({ projectId, mode, onClose }: TaskFormModalProps) {
  const isEdit = mode.type === 'edit'
  const canPickMember = isEdit && mode.kind === 'task'
  const originalAssignee = isEdit ? norm(mode.target.assignee) : ''
  const originalUserId = isEdit && mode.target.assigneeUserId != null ? String(mode.target.assigneeUserId) : ''
  const firstAssignment = isEdit && originalAssignee === '' && originalUserId === ''

  const { data: members } = useListMembers(projectId, { query: { enabled: canPickMember } })
  const activeMembers = (members ?? []).filter((m) => m.active)

  const schema = useMemo(
    () =>
      z
        .object({
          name: z.string().trim().min(1, '이름을 입력하세요'),
          dept: z.string().optional(),
          assignee: z.string().optional(),
          assigneeUserId: z.string().optional(),
          plannedStart: z.string().optional(),
          plannedEnd: z.string().optional(),
          reason: z.string().optional(),
        })
        .refine((v) => !v.plannedStart || !v.plannedEnd || v.plannedEnd >= v.plannedStart, {
          message: '종료일은 시작일 이후여야 합니다',
          path: ['plannedEnd'],
        })
        .refine(
          (v) =>
            !isEdit || firstAssignment || !!norm(v.reason)
            || (norm(v.assignee) === originalAssignee && (v.assigneeUserId ?? '') === originalUserId),
          { message: '담당자를 바꾸려면 변경 사유를 입력하세요', path: ['reason'] },
        ),
    [isEdit, firstAssignment, originalAssignee, originalUserId],
  )
  type FormValues = z.infer<typeof schema>

  const {
    register,
    handleSubmit,
    control,
    formState: { errors },
  } = useForm<FormValues>({
    resolver: zodResolver(schema),
    defaultValues: isEdit
      ? {
          name: mode.target.name, dept: mode.target.dept ?? '', assignee: mode.target.assignee ?? '',
          assigneeUserId: originalUserId, reason: '',
        }
      : { name: '', dept: '', assignee: '', plannedStart: '', plannedEnd: '' },
  })
  const watchedAssignee = useWatch({ control, name: 'assignee' })
  const watchedUserId = useWatch({ control, name: 'assigneeUserId' }) ?? ''
  const pickedMember = activeMembers.find((m) => String(m.userId) === watchedUserId)

  const invalidate = useInvalidateWbs(projectId)
  const onSuccess = async () => {
    await invalidate()
    onClose()
  }
  const createProcess = useCreateProcess({ mutation: { onSuccess } })
  const createSubTask = useCreateSubTask({ mutation: { onSuccess } })
  const updateTask = useUpdateTask({ mutation: { onSuccess } })
  const active = isEdit ? updateTask : mode.type === 'create-process' ? createProcess : createSubTask

  // 참여자를 고르면 그 이름이 담당자가 된다 (직접 입력보다 우선)
  const effectiveAssignee = pickedMember ? (pickedMember.displayName ?? '') : norm(watchedAssignee)
  const assigneeChanged = isEdit && (effectiveAssignee !== originalAssignee || watchedUserId !== originalUserId)
  const needsReason = assigneeChanged && !firstAssignment

  const onSubmit = (v: FormValues) => {
    if (mode.type === 'edit') {
      updateTask.mutate({
        projectId,
        taskId: mode.target.taskId,
        data: {
          name: v.name.trim(),
          dept: norm(v.dept),
          ...(pickedMember ? { assigneeUserId: pickedMember.userId } : { assignee: norm(v.assignee) }),
          ...(needsReason ? { reason: norm(v.reason) } : {}),
        },
      })
      return
    }
    const data = {
      name: v.name.trim(),
      dept: norm(v.dept) || undefined,
      assignee: norm(v.assignee) || undefined,
      plannedStart: v.plannedStart || undefined,
      plannedEnd: v.plannedEnd || undefined,
    }
    if (mode.type === 'create-process') createProcess.mutate({ projectId, data })
    else createSubTask.mutate({ projectId, parentId: mode.parentId, data })
  }

  const title =
    mode.type === 'create-process' ? '공정 추가'
      : mode.type === 'create-subtask' ? '세부 Task 추가'
        : mode.kind === 'process' ? '공정 정보 수정' : 'Task 정보 수정'
  const subtitle =
    mode.type === 'create-subtask' ? `공정 · ${mode.parentName}`
      : mode.type === 'edit' ? mode.target.name : undefined

  return (
    <Modal
      title={title}
      subtitle={subtitle}
      onClose={onClose}
      footer={
        <>
          <button type="button" onClick={onClose} className={secondaryButtonClass}>취소</button>
          <button type="submit" form="task-form" disabled={active.isPending} className={primaryButtonClass}>
            {active.isPending ? '저장 중…' : isEdit ? '저장' : '추가'}
          </button>
        </>
      }
    >
      <form id="task-form" onSubmit={handleSubmit(onSubmit)} noValidate className="space-y-4 px-6 py-5">
        <div>
          <label htmlFor="task-name" className="block text-sm font-medium text-gray-700">
            {mode.type === 'create-process' || (isEdit && mode.kind === 'process') ? '공정명' : 'Task명'}{' '}
            <span className="text-red-500">*</span>
          </label>
          <input id="task-name" type="text" {...register('name')} className={inputClass} />
          <FormError message={errors.name?.message} />
        </div>

        <div className="grid grid-cols-2 gap-3">
          <div>
            <label htmlFor="task-dept" className="block text-sm font-medium text-gray-700">담당 부서</label>
            <input id="task-dept" type="text" {...register('dept')} className={inputClass} />
          </div>
          <div>
            <label htmlFor="task-assignee" className="block text-sm font-medium text-gray-700">담당자</label>
            <input
              id="task-assignee"
              type="text"
              {...register('assignee')}
              disabled={!!pickedMember}
              placeholder={canPickMember ? '외부 인력은 직접 입력' : undefined}
              className={inputClass}
            />
          </div>
        </div>

        {canPickMember && (
          <div>
            <label htmlFor="task-assignee-user" className="block text-sm font-medium text-gray-700">
              참여자 중에서 선택
            </label>
            <select id="task-assignee-user" {...register('assigneeUserId')} className={inputClass}>
              <option value="">선택 안 함 (직접 입력)</option>
              {activeMembers.map((m) => (
                <option key={m.memberId} value={String(m.userId)}>
                  {m.displayName} · {affiliationText(m.affiliations, m.deptName) || '부서 미지정'}
                </option>
              ))}
            </select>
            <p className="mt-1 text-xs text-slate-400">참여자로 지정하면 내 업무와 알림에 반영됩니다.</p>
          </div>
        )}

        {!isEdit && (
          <div className="grid grid-cols-2 gap-3">
            <div>
              <label htmlFor="task-start" className="block text-sm font-medium text-gray-700">계획 시작일</label>
              <input id="task-start" type="date" {...register('plannedStart')} className={inputClass} />
            </div>
            <div>
              <label htmlFor="task-end" className="block text-sm font-medium text-gray-700">계획 종료일</label>
              <input id="task-end" type="date" {...register('plannedEnd')} className={inputClass} />
              <FormError message={errors.plannedEnd?.message} />
            </div>
          </div>
        )}

        {isEdit && (
          <p className="text-xs text-slate-400">계획 일정은 상세 창의 "일정 변경"에서 사유와 함께 바꿉니다.</p>
        )}

        {assigneeChanged && firstAssignment && (
          <p className="text-xs text-slate-500">
            첫 배정은 사유 없이 저장됩니다: <strong>{effectiveAssignee || '미지정'}</strong>
          </p>
        )}

        {needsReason && (
          <div className="rounded-md border border-amber-200 bg-amber-50 p-3">
            <p className="text-xs text-amber-800">
              담당자 변경: <strong>{originalAssignee || '미지정'}</strong> →{' '}
              <strong>{effectiveAssignee || '미지정'}</strong>
            </p>
            <label htmlFor="task-reason" className="mt-2 block text-sm font-medium text-gray-700">
              변경 사유 <span className="text-red-500">*</span>
            </label>
            <textarea id="task-reason" rows={2} {...register('reason')} className={inputClass} />
            <FormError message={errors.reason?.message} />
          </div>
        )}
      </form>

      <ServerError message={active.error ? toErrorMessage(active.error) : null} />
    </Modal>
  )
}
