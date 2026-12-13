import { useQueryClient } from '@tanstack/react-query'
import { useGetAuthConfig, useLogout } from '@/api/generated/auth/auth'

/** 사이드바 로그아웃 (아이디·비밀번호 로그인일 때만, 개발 모드에는 없음) */
export function LogoutButton() {
  const queryClient = useQueryClient()
  const { data } = useGetAuthConfig()
  const logout = useLogout({
    mutation: {
      onSettled: () => {
        queryClient.clear()
        window.location.assign('/login')
      },
    },
  })
  if (data?.mode !== 'form') return null
  return (
    <button
      type="button"
      onClick={() => logout.mutate()}
      disabled={logout.isPending}
      className="mt-3 w-full rounded border border-slate-600 py-1 text-xs text-slate-300 hover:bg-slate-700 disabled:opacity-50"
    >
      로그아웃
    </button>
  )
}
