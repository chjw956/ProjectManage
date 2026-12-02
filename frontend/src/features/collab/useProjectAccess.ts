import { useMe } from '@/api/generated/me/me'
import { useListMembers } from '@/api/generated/member/member'

/**
 * 화면 표시용 권한 추정 (실제 검사는 서버가 한다).
 * canWrite: 활성 PM·참여자, isPm: 활성 PM
 */
export function useProjectAccess(projectId: number) {
  const { data: me } = useMe()
  const { data: members } = useListMembers(projectId)
  const mine = (members ?? []).filter((m) => m.active && m.userId === me?.userId)
  return {
    me,
    members: (members ?? []).filter((m) => m.active),
    canWrite: mine.some((m) => m.role === 'PM' || m.role === 'MEMBER'),
    isPm: mine.some((m) => m.role === 'PM'),
  }
}
