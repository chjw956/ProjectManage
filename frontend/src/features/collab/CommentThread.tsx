import { useQueryClient } from '@tanstack/react-query'
import { useMemo, useRef, useState } from 'react'
import {
  getListCommentsQueryKey,
  useCreateComment,
  useDeleteComment,
  useEditComment,
  useListComments,
} from '@/api/generated/collab/collab'
import type { CommentResponse, MemberResponse } from '@/api/generated/model'
import { ServerError } from '@/components/Modal'
import { toErrorMessage } from '@/lib/api-error'

type TargetType = 'TASK' | 'ISSUE' | 'DECISION' | 'PAYMENT'

interface Props {
  projectId: number
  targetType: TargetType
  targetId: number
  /** @멘션 자동 완성 후보 (사업 활성 참여자) */
  members: MemberResponse[]
  meUserId?: number
}

function when(iso?: string) {
  if (!iso) return ''
  const d = new Date(iso)
  return `${d.getMonth() + 1}/${d.getDate()} ${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`
}

/** 본문의 @계정을 굵게 표시 */
function Body({ text }: { text: string }) {
  const parts = text.split(/(@[A-Za-z0-9._-]+)/g)
  return (
    <p className="whitespace-pre-wrap break-words text-sm text-slate-700">
      {parts.map((p, i) => (p.startsWith('@') ? <strong key={i} className="text-blue-700">{p}</strong> : p))}
    </p>
  )
}

/** 입력창 + @ 자동 완성 */
function Composer({ members, placeholder, onSubmit, pending, autoFocus, initial = '', submitLabel = '댓글 달기' }: {
  members: MemberResponse[]; placeholder: string; onSubmit: (body: string) => void; pending: boolean
  autoFocus?: boolean; initial?: string; submitLabel?: string
}) {
  const [body, setBody] = useState(initial)
  const ref = useRef<HTMLTextAreaElement>(null)
  const token = useMemo(() => /(?:^|\s)@([A-Za-z0-9._-]*)$/.exec(body)?.[1], [body])
  const candidates = token === undefined ? [] : members
    .filter((m) => (m.username ?? '').toLowerCase().startsWith(token.toLowerCase())
      || (m.displayName ?? '').startsWith(token))
    .slice(0, 5)

  const pick = (username?: string) => {
    if (!username) return
    setBody(body.replace(/@([A-Za-z0-9._-]*)$/, `@${username} `))
    ref.current?.focus()
  }
  const submit = () => {
    if (!body.trim()) return
    onSubmit(body.trim())
    setBody('')
  }

  return (
    <div className="relative">
      <textarea
        ref={ref}
        aria-label={placeholder}
        autoFocus={autoFocus}
        rows={2}
        value={body}
        onChange={(e) => setBody(e.target.value)}
        onKeyDown={(e) => { if (e.key === 'Enter' && (e.metaKey || e.ctrlKey)) submit() }}
        placeholder={placeholder}
        className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm focus:border-blue-500 focus:outline-none"
      />
      {candidates.length > 0 && (
        <ul role="listbox" aria-label="멘션 후보" className="absolute bottom-full left-0 z-10 mb-1 w-64 rounded-md border border-slate-200 bg-white shadow-lg">
          {candidates.map((m) => (
            <li key={m.userId}>
              <button type="button" role="option" aria-selected={false} onClick={() => pick(m.username)}
                className="block w-full px-3 py-1.5 text-left text-sm hover:bg-slate-50">
                {m.displayName} <span className="text-xs text-slate-400">@{m.username}</span>
              </button>
            </li>
          ))}
        </ul>
      )}
      <div className="mt-1 flex items-center justify-between">
        <span className="text-[11px] text-slate-400">@계정으로 멘션 · Ctrl+Enter로 등록</span>
        <button type="button" onClick={submit} disabled={pending || !body.trim()}
          className="rounded-md bg-blue-600 px-3 py-1 text-xs font-medium text-white hover:bg-blue-700 disabled:opacity-40">
          {pending ? '등록 중…' : submitLabel}
        </button>
      </div>
    </div>
  )
}

/** Task·이슈·결정 공통 댓글 (slice-collab-work §C). 삭제는 흔적을 남긴다 */
export function CommentThread({ projectId, targetType, targetId, members, meUserId }: Props) {
  const queryClient = useQueryClient()
  const params = { targetType, targetId }
  const { data: comments, isLoading, isError } = useListComments(projectId, params)
  const invalidate = () => queryClient.invalidateQueries({ queryKey: getListCommentsQueryKey(projectId, params) })
  const [unreachable, setUnreachable] = useState<string[]>([])
  const [replyTo, setReplyTo] = useState<number | null>(null)
  const [editing, setEditing] = useState<number | null>(null)

  const create = useCreateComment({
    mutation: {
      onSuccess: async (r) => {
        setUnreachable(r.unreachableMentions ?? [])
        setReplyTo(null)
        await invalidate()
      },
    },
  })
  const edit = useEditComment({ mutation: { onSuccess: async () => { setEditing(null); await invalidate() } } })
  const remove = useDeleteComment({ mutation: { onSuccess: invalidate } })

  const roots = (comments ?? []).filter((c) => c.parentCommentId == null)
  const repliesOf = (id?: number) => (comments ?? []).filter((c) => c.parentCommentId === id)

  const item = (c: CommentResponse, isReply = false) => (
    <li key={c.commentId} className={isReply ? 'ml-6 border-l-2 border-slate-100 pl-3' : ''}>
      <div className="flex items-center gap-2 text-xs text-slate-500">
        <span className="font-medium text-slate-700">{c.author?.displayName}</span>
        <span>{when(c.createdAt)}</span>
        {c.edited && !c.deleted && <span>(수정됨)</span>}
      </div>
      {c.deleted ? (
        <p className="text-sm italic text-slate-400">삭제된 댓글입니다.</p>
      ) : editing === c.commentId ? (
        <Composer members={members} placeholder="댓글 수정" initial={c.body ?? ''} submitLabel="저장" autoFocus
          pending={edit.isPending} onSubmit={(body) => edit.mutate({ projectId, commentId: c.commentId!, data: { body } })} />
      ) : (
        <Body text={c.body ?? ''} />
      )}
      {!c.deleted && editing !== c.commentId && (
        <div className="mt-0.5 flex gap-3 text-[11px] text-slate-400">
          {!isReply && <button type="button" aria-label="답글 달기" onClick={() => setReplyTo(c.commentId!)} className="hover:text-slate-700">답글</button>}
          {c.author?.userId === meUserId && (
            <>
              <button type="button" aria-label="댓글 수정" onClick={() => setEditing(c.commentId!)} className="hover:text-slate-700">수정</button>
              <button type="button" aria-label="댓글 삭제" onClick={() => remove.mutate({ projectId, commentId: c.commentId! })}
                className="hover:text-red-600">삭제</button>
            </>
          )}
        </div>
      )}
      {!isReply && (
        <>
          <ul className="mt-2 space-y-2">{repliesOf(c.commentId).map((r) => item(r, true))}</ul>
          {replyTo === c.commentId && (
            <div className="ml-6 mt-2">
              <Composer members={members} placeholder="답글 쓰기" autoFocus pending={create.isPending}
                onSubmit={(body) => create.mutate({ projectId, data: { targetType, targetId, parentCommentId: c.commentId, body } })} />
            </div>
          )}
        </>
      )}
    </li>
  )

  return (
    <section aria-label="댓글" className="space-y-3">
      <h3 className="text-sm font-semibold text-slate-800">댓글 {comments ? `(${comments.filter((c) => !c.deleted).length})` : ''}</h3>
      {isLoading && <p className="text-xs text-slate-400">불러오는 중…</p>}
      {isError && <p className="text-xs text-red-600">댓글을 불러오지 못했습니다.</p>}
      {comments && comments.length === 0 && <p className="text-xs text-slate-400">아직 댓글이 없습니다.</p>}
      <ul className="space-y-3">{roots.map((c) => item(c))}</ul>
      {unreachable.length > 0 && (
        <p role="status" className="rounded-md bg-amber-50 px-3 py-2 text-xs text-amber-800">
          {unreachable.map((u) => `@${u}`).join(', ')}님은 이 사업을 볼 수 없거나 없는 계정이라 알림을 보내지 않았습니다.
        </p>
      )}
      <Composer members={members} placeholder="댓글 쓰기" pending={create.isPending}
        onSubmit={(body) => create.mutate({ projectId, data: { targetType, targetId, body } })} />
      <ServerError message={create.error ? toErrorMessage(create.error) : edit.error ? toErrorMessage(edit.error) : remove.error ? toErrorMessage(remove.error) : null} />
    </section>
  )
}
