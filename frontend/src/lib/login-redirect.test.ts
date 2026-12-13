import { safeNext, shouldRedirectToLogin } from './login-redirect'

describe('safeNext', () => {
  it('같은 사이트 경로만 받는다', () => {
    expect(safeNext('/projects/1/home?tab=a')).toBe('/projects/1/home?tab=a')
    expect(safeNext('https://evil.example')).toBe('/dashboard')
    expect(safeNext('//evil.example')).toBe('/dashboard')
    expect(safeNext('/\\evil.example')).toBe('/dashboard')
    expect(safeNext('/login')).toBe('/dashboard')
    expect(safeNext(null)).toBe('/dashboard')
  })
})

describe('shouldRedirectToLogin', () => {
  it('401이고 로그인 API·화면이 아닐 때만', () => {
    expect(shouldRedirectToLogin(401, '/api/v1/me', '/dashboard')).toBe(true)
    expect(shouldRedirectToLogin(403, '/api/v1/me', '/dashboard')).toBe(false)
    expect(shouldRedirectToLogin(401, '/api/auth/login', '/login')).toBe(false)
    expect(shouldRedirectToLogin(401, '/api/v1/me', '/login')).toBe(false)
  })
})
