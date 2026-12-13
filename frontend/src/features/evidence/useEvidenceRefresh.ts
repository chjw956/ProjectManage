import { useQueryClient } from '@tanstack/react-query'

/** 증빙이 바뀌면 증빙 현황·비목 표·대시보드·타임라인을 함께 새로 읽는다 */
export function useEvidenceRefresh(projectId: number) {
  const queryClient = useQueryClient()
  const prefixes = ['evidence', 'grant', 'timeline'].map((s) => `/api/v1/projects/${projectId}/${s}`)
  return () => queryClient.invalidateQueries({
    predicate: (q) => typeof q.queryKey[0] === 'string'
      && (prefixes.some((p) => (q.queryKey[0] as string).startsWith(p)) || q.queryKey[0] === '/api/v1/projects'),
  })
}
