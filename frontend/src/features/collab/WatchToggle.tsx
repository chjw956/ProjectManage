import { useQueryClient } from '@tanstack/react-query'
import { getListWatchersQueryKey, useListWatchers, useSetMyWatch } from '@/api/generated/collab/collab'

type TargetType = 'TASK' | 'ISSUE' | 'DECISION' | 'PAYMENT'

/** 관찰: 새 댓글 알림을 받는다 (담당자·댓글 작성자·멘션된 사람은 자동 등록) */
export function WatchToggle({ projectId, targetType, targetId, meUserId }: {
  projectId: number; targetType: TargetType; targetId: number; meUserId?: number
}) {
  const queryClient = useQueryClient()
  const params = { targetType, targetId }
  const { data: watchers } = useListWatchers(projectId, params)
  const set = useSetMyWatch({
    mutation: { onSuccess: () => queryClient.invalidateQueries({ queryKey: getListWatchersQueryKey(projectId, params) }) },
  })
  const watching = (watchers ?? []).some((w) => w.userId === meUserId)
  return (
    <button type="button" aria-pressed={watching}
      title={(watchers ?? []).map((w) => w.displayName).join(', ') || '관찰자 없음'}
      onClick={() => set.mutate({ projectId, data: { targetType, targetId, watching: !watching } })}
      className={`rounded-md border px-2 py-1 text-xs ${watching ? 'border-blue-300 bg-blue-50 text-blue-700' : 'border-slate-300 text-slate-600 hover:bg-slate-50'}`}>
      {watching ? '관찰 중' : '관찰'} · {(watchers ?? []).length}
    </button>
  )
}
