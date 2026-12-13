/** 로그인 뒤 돌아갈 경로. 같은 사이트 경로(`/`로 시작, `//`·`/\` 아님)만 받고, 아니면 대시보드 */
export function safeNext(next: string | null | undefined): string {
  if (!next || !next.startsWith('/') || next.startsWith('//') || next.startsWith('/\\') || next.startsWith('/login')) {
    return '/dashboard'
  }
  return next
}

/** 401이면 로그인 화면으로 (지금 경로를 next로). 로그인 API·로그인 화면 자신은 제외 */
export function shouldRedirectToLogin(status: number | undefined, url: string | undefined, pathname: string): boolean {
  if (status !== 401) return false
  if (url?.startsWith('/api/auth/')) return false
  return !pathname.startsWith('/login')
}
