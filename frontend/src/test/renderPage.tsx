/* eslint-disable react/only-export-components -- 테스트 도우미: 빠른 새로고침과 무관 */
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render } from '@testing-library/react'
import { useEffect } from 'react'
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom'

/** 마지막으로 렌더링된 URL 쿼리 (필터가 URL에 남는지 확인용) */
export const location = { search: '' }

function SearchSpy() {
  const { search } = useLocation()
  useEffect(() => {
    location.search = search
  }, [search])
  return null
}

/** 사업 하위 화면 렌더링 (라우트 파라미터·URL 쿼리 확인용) */
export function renderProjectPage(path: string, element: React.ReactNode, url: string) {
  const qc = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return render(
    <QueryClientProvider client={qc}>
      <MemoryRouter initialEntries={[url]}>
        <Routes>
          <Route path={path} element={<>{element}<SearchSpy /></>} />
        </Routes>
      </MemoryRouter>
    </QueryClientProvider>,
  )
}
