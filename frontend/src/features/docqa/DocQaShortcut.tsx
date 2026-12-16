import { Link } from 'react-router-dom'
import { docqaLink, useDocQaStatus } from './docqa'

/** "챗봇에 묻기" 바로가기 (결정 U-5). 챗봇이 꺼져 있거나 기밀 사업이면 보이지 않는다 */
export function DocQaShortcut({ projectId, q, secret }: { projectId: number; q?: string; secret?: boolean }) {
  const { data } = useDocQaStatus(projectId, { secret })
  if (!data?.enabled) return null
  return (
    <Link to={docqaLink(projectId, q)}
      className="inline-flex items-center gap-1 rounded-lg border border-blue-200 bg-blue-50 px-2.5 py-1 text-xs font-medium text-blue-700 hover:bg-blue-100">
      챗봇에 묻기
    </Link>
  )
}
