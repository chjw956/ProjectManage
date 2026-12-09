import { useQueryClient } from '@tanstack/react-query'

/**
 * 이슈·결정·주간 업데이트를 바꾸면 타임라인·사업 홈(열린 이슈 수, 상태 신호, 최근 동향)·대시보드도 바뀐다.
 * 그 사업 아래 쿼리와 사업 목록을 함께 무효화한다.
 */
export function useInvalidateRecords(projectId: number) {
  const queryClient = useQueryClient()
  const prefix = `/api/v1/projects/${projectId}`
  return () =>
    queryClient.invalidateQueries({
      predicate: (q) => {
        const key = q.queryKey[0]
        return typeof key === 'string' && (key.startsWith(prefix) || key === '/api/v1/projects' || key === '/api/v1/me/work')
      },
    })
}
