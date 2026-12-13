import Axios from 'axios'
import type { AxiosRequestConfig } from 'axios'
import { shouldRedirectToLogin } from '@/lib/login-redirect'

const baseAxios = Axios.create({
  baseURL: '',
  headers: { 'Content-Type': 'application/json' },
  // 배열 쿼리는 types=A&types=B (Spring @RequestParam List 바인딩). 기본값 types[]=A는 받지 못한다
  paramsSerializer: { indexes: null },
})

// 로그인 세션이 없으면(401) 로그인 화면으로 보낸다. CSRF: axios가 같은 출처 요청에 XSRF-TOKEN 쿠키를 X-XSRF-TOKEN 헤더로 자동으로 붙인다
baseAxios.interceptors.response.use(
  (response) => response,
  (error: unknown) => {
    if (Axios.isAxiosError(error) && typeof window !== 'undefined'
      && shouldRedirectToLogin(error.response?.status, error.config?.url, window.location.pathname)) {
      const next = window.location.pathname + window.location.search
      window.location.assign(`/login?next=${encodeURIComponent(next)}`)
    }
    return Promise.reject(error)
  },
)

/**
 * orval 커스텀 뮤테이터.
 * AxiosRequestConfig를 받아 response.data만 반환한다.
 */
export const axiosInstance = <T>(
  config: AxiosRequestConfig,
  options?: AxiosRequestConfig,
): Promise<T> =>
  baseAxios({ ...config, ...options }).then((res) => res.data as T)

export default axiosInstance
