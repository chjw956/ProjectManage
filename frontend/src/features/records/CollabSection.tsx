import { AttachmentList } from '@/features/collab/AttachmentList'
import { CommentThread } from '@/features/collab/CommentThread'
import { WatchToggle } from '@/features/collab/WatchToggle'
import { useProjectAccess } from '@/features/collab/useProjectAccess'

type Target = 'ISSUE' | 'DECISION' | 'PAYMENT'

/** 이슈·결정·집행 항목 상세의 관찰·근거 문서(첨부)·댓글 — 업무 카드와 같은 공통 기능 */
export function CollabSection({ projectId, targetType, targetId, attachmentTitle }: {
  projectId: number; targetType: Target; targetId: number; attachmentTitle?: string
}) {
  const { me, members, canWrite } = useProjectAccess(projectId)
  return (
    <div className="space-y-5 border-t border-slate-100 px-6 py-5">
      <div className="flex items-center justify-between">
        {attachmentTitle ? <h3 className="text-sm font-semibold text-slate-700">{attachmentTitle}</h3> : <span />}
        <WatchToggle projectId={projectId} targetType={targetType} targetId={targetId} meUserId={me?.userId} />
      </div>
      <AttachmentList projectId={projectId} targetType={targetType} targetId={targetId} canWrite={canWrite} />
      <CommentThread projectId={projectId} targetType={targetType} targetId={targetId} members={members} meUserId={me?.userId} />
    </div>
  )
}
