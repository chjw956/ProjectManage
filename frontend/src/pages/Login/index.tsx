import { zodResolver } from '@hookform/resolvers/zod'
import { useQueryClient } from '@tanstack/react-query'
import { useForm } from 'react-hook-form'
import { Link, useNavigate, useSearchParams } from 'react-router-dom'
import { z } from 'zod'
import { useGetAuthConfig, useLogin } from '@/api/generated/auth/auth'
import { toErrorMessage } from '@/lib/api-error'
import { safeNext } from '@/lib/login-redirect'

const schema = z.object({
  username: z.string().trim().min(1, '아이디를 입력하세요.').max(200),
  password: z.string().min(1, '비밀번호를 입력하세요.').max(200),
})
type Form = z.infer<typeof schema>

/** 사내 AD 아이디·비밀번호 로그인 (docs/plans/pilot-auth-deploy.md A-5). 비밀번호는 서버에 저장하지 않는다 */
export function LoginPage() {
  const [params] = useSearchParams()
  const navigate = useNavigate()
  const queryClient = useQueryClient()
  const next = safeNext(params.get('next'))
  const config = useGetAuthConfig()
  const login = useLogin({
    mutation: {
      onSuccess: () => {
        queryClient.clear()
        navigate(next, { replace: true })
      },
    },
  })
  const { register, handleSubmit, formState: { errors } } = useForm<Form>({
    resolver: zodResolver(schema),
    defaultValues: { username: '', password: '' },
  })

  const mode = config.data?.mode
  return (
    <div className="flex min-h-screen items-center justify-center bg-slate-100 p-6">
      <div className="w-full max-w-sm rounded-xl border border-slate-200 bg-white p-8 shadow-sm">
        <h1 className="text-xl font-bold text-slate-800">ProjTrack</h1>
        <p className="mt-1 text-sm text-slate-500">사내 계정(AD)으로 로그인하세요.</p>

        {config.isLoading && <div className="mt-6 h-32 animate-pulse rounded bg-slate-100" />}
        {config.isError && <p className="mt-6 text-sm text-red-700">서버에 연결할 수 없습니다. 잠시 뒤 다시 시도하세요.</p>}
        {mode === 'dev' && (
          <p className="mt-6 text-sm text-slate-600">
            개발 모드입니다. 로그인 없이 쓸 수 있습니다. <Link to="/dashboard" className="text-blue-600 hover:underline">대시보드로</Link>
          </p>
        )}
        {mode === 'none' && (
          <p className="mt-6 text-sm text-red-700">로그인 방식이 설정되지 않았습니다. 시스템 관리자에게 문의하세요.</p>
        )}
        {mode === 'form' && (
          <form
            className="mt-6 space-y-4"
            noValidate
            onSubmit={handleSubmit((v) => login.mutate({ data: { username: v.username.trim(), password: v.password } }))}
          >
            <label className="block text-sm">
              <span className="text-slate-700">아이디</span>
              <input
                {...register('username')}
                autoComplete="username"
                autoFocus
                className="mt-1 w-full rounded-md border border-slate-300 px-3 py-2 text-sm focus:border-blue-500 focus:outline-none"
              />
              {errors.username && <span className="mt-1 block text-xs text-red-600">{errors.username.message}</span>}
            </label>
            <label className="block text-sm">
              <span className="text-slate-700">비밀번호</span>
              <input
                {...register('password')}
                type="password"
                autoComplete="current-password"
                className="mt-1 w-full rounded-md border border-slate-300 px-3 py-2 text-sm focus:border-blue-500 focus:outline-none"
              />
              {errors.password && <span className="mt-1 block text-xs text-red-600">{errors.password.message}</span>}
            </label>
            {login.isError && (
              <p role="alert" className="text-sm text-red-700">
                {toErrorMessage(login.error, '로그인하지 못했습니다. 잠시 뒤 다시 시도하세요.')}
              </p>
            )}
            <button
              type="submit"
              disabled={login.isPending}
              className="w-full rounded-md bg-blue-600 py-2 text-sm font-semibold text-white hover:bg-blue-700 disabled:opacity-60"
            >
              {login.isPending ? '확인 중…' : '로그인'}
            </button>
            <p className="text-xs text-slate-400">5번 틀리면 15분 동안 로그인할 수 없습니다.</p>
          </form>
        )}
      </div>
    </div>
  )
}
