import { useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import {
  getListAttachmentsQueryKey,
  useAddAttachment,
  useListAttachments,
  useRemoveAttachment,
} from '@/api/generated/collab/collab'
import { ServerError } from '@/components/Modal'
import { toErrorMessage } from '@/lib/api-error'

type TargetType = 'TASK' | 'ISSUE' | 'DECISION' | 'PAYMENT' | 'EVIDENCE'

/** 첨부 = 원본 위치 링크 (NAS 경로 또는 URL, 업로드 없음) */
export function AttachmentList({ projectId, targetType, targetId, canWrite, title: heading = '첨부', onChanged }: {
  projectId: number; targetType: TargetType; targetId: number; canWrite: boolean
  title?: string
  /** 붙이거나 뗀 뒤 (증빙: 파일 유무로 상태가 바뀌므로 상위 목록도 새로 읽는다) */
  onChanged?: () => void
}) {
  const queryClient = useQueryClient()
  const params = { targetType, targetId }
  const { data } = useListAttachments(projectId, params)
  const invalidate = async () => {
    await queryClient.invalidateQueries({ queryKey: getListAttachmentsQueryKey(projectId, params) })
    onChanged?.()
  }
  const [open, setOpen] = useState(false)
  const [title, setTitle] = useState('')
  const [source, setSource] = useState<'NAS' | 'URL'>('NAS')
  const [location, setLocation] = useState('')
  const add = useAddAttachment({
    mutation: { onSuccess: async () => { setOpen(false); setTitle(''); setLocation(''); await invalidate() } },
  })
  const remove = useRemoveAttachment({ mutation: { onSuccess: invalidate } })

  return (
    <section aria-label={heading} className="space-y-2">
      <div className="flex items-center justify-between">
        <h3 className="text-sm font-semibold text-slate-800">{heading} {data ? `(${data.length})` : ''}</h3>
        {canWrite && !open && (
          <button type="button" onClick={() => setOpen(true)} className="text-xs text-blue-600 hover:underline">+ 링크 붙이기</button>
        )}
      </div>
      <ul className="space-y-1">
        {(data ?? []).map((a) => (
          <li key={a.documentId} className="flex items-center gap-2 text-sm">
            <span className="rounded bg-slate-100 px-1.5 text-[10px] font-medium text-slate-500">{a.source}</span>
            {a.source === 'URL'
              ? <a href={a.location} target="_blank" rel="noreferrer" className="truncate text-blue-600 hover:underline">{a.title}</a>
              : <span className="truncate text-slate-700" title={a.location}>{a.title}</span>}
            {a.source === 'NAS' && <code className="truncate text-[11px] text-slate-400">{a.location}</code>}
            {canWrite && (
              <button type="button" aria-label={`${a.title} 떼기`}
                onClick={() => remove.mutate({ projectId, documentId: a.documentId!, params })}
                className="ml-auto text-xs text-slate-400 hover:text-red-600">떼기</button>
            )}
          </li>
        ))}
      </ul>
      {open && (
        <div className="space-y-2 rounded-md border border-slate-200 p-3">
          <div className="flex gap-2">
            <select aria-label="첨부 종류" value={source} onChange={(e) => setSource(e.target.value as 'NAS' | 'URL')}
              className="rounded-md border border-slate-300 px-2 py-1 text-xs">
              <option value="NAS">NAS 파일</option>
              <option value="URL">URL</option>
            </select>
            <input aria-label="첨부 제목" value={title} onChange={(e) => setTitle(e.target.value)} placeholder="제목"
              className="flex-1 rounded-md border border-slate-300 px-2 py-1 text-xs" />
          </div>
          <input aria-label="첨부 위치" value={location} onChange={(e) => setLocation(e.target.value)}
            placeholder={source === 'NAS' ? '/mnt/nas/… (이 사업에 등록된 폴더 아래 파일)' : 'https://…'}
            className="w-full rounded-md border border-slate-300 px-2 py-1 text-xs" />
          <div className="flex justify-end gap-2">
            <button type="button" onClick={() => setOpen(false)} className="text-xs text-slate-500">취소</button>
            <button type="button" disabled={!title.trim() || !location.trim() || add.isPending}
              onClick={() => add.mutate({ projectId, data: { targetType, targetId, title: title.trim(), source, location: location.trim() } })}
              className="rounded-md bg-blue-600 px-3 py-1 text-xs text-white disabled:opacity-40">붙이기</button>
          </div>
        </div>
      )}
      <ServerError message={add.error ? toErrorMessage(add.error) : remove.error ? toErrorMessage(remove.error) : null} />
    </section>
  )
}
