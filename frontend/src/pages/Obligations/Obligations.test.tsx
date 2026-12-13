import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { render } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { MemoryRouter } from 'react-router-dom'
import { server } from '@/test/setup'
import { ObligationsPage } from './index'

const renderPage = (url: string) => render(
  <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
    <MemoryRouter initialEntries={[url]}><ObligationsPage /></MemoryRouter>
  </QueryClientProvider>,
)

describe('ObligationsPage', () => {
  it('달의 6주 기간으로 조회하고, 사업명을 붙여 보여 준다. 누르면 사업 화면 링크', async () => {
    const urls: string[] = []
    server.use(http.get('/api/v1/obligations', async ({ request }) => {
      urls.push(request.url)
      const { obligationsFixture } = await import('@/test/handlers/obligationHandlers')
      return HttpResponse.json(obligationsFixture)
    }))
    const user = userEvent.setup()
    renderPage('/obligations?month=2026-12')
    const chip = await within(await screen.findByTestId('day-2026-12-23')).findByRole('button', { name: /가상 중간보고/ })
    expect(chip).toHaveTextContent('가상 정부과제 · 가상 중간보고')
    expect(urls[0]).toContain('from=2026-11-30')
    expect(urls[0]).toContain('to=2027-01-10')
    await user.click(chip)
    expect(screen.getByRole('link', { name: '사업에서 보기' })).toHaveAttribute('href', '/projects/1/gov?obligation=3')
  })

  it('일정이 없으면 빈 상태', async () => {
    server.use(http.get('/api/v1/obligations', () => HttpResponse.json([])))
    renderPage('/obligations?month=2026-12')
    expect(await screen.findByText('이 기간에 의무 일정이 없습니다.')).toBeInTheDocument()
  })
})
