import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen, within } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { http, HttpResponse } from 'msw'
import { server } from '@/test/setup'
import { MyWorkPage } from './index'

function renderPage() {
  const qc = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return render(
    <QueryClientProvider client={qc}>
      <MemoryRouter><MyWorkPage /></MemoryRouter>
    </QueryClientProvider>,
  )
}

describe('MyWorkPage', () => {
  it('7일 내 마감·지연, 위험 신호, 배정 업무를 보여 준다', async () => {
    renderPage()
    const due = (await screen.findByText('7일 내 마감·지연')).closest('section')!
    expect(within(due).getByText('지난 업무')).toBeInTheDocument()
    expect(within(due).getByText('지연 D+4')).toBeInTheDocument()
    expect(within(due).getByText('D-3')).toBeInTheDocument()
    expect(within(due).queryByText('여유 있는 업무')).not.toBeInTheDocument()

    const risks = screen.getByText('내가 PM인 사업의 위험 신호').closest('section')!
    expect(within(risks).getByText('주의')).toBeInTheDocument()
    expect(within(risks).getByText('열린 상급 이슈 1건')).toBeInTheDocument()

    const assigned = screen.getByText('나에게 배정된 업무').closest('section')!
    expect(within(assigned).getAllByRole('listitem')).toHaveLength(3)

    const mentions = screen.getByText('나를 멘션한 글 (14일)').closest('section')!
    expect(within(mentions).getByText('@kminj 검토 부탁드립니다')).toBeInTheDocument()
    expect(within(mentions).getByText('박태현')).toBeInTheDocument()
  })

  it('비어 있으면 구역마다 안내 문구', async () => {
    server.use(http.get('/api/v1/me/work', () => HttpResponse.json({ assigned: [], dueSoon: [], pmRisks: [], mentions: [] })))
    renderPage()
    expect(await screen.findByText('배정된 업무가 없습니다.')).toBeInTheDocument()
    expect(screen.getByText('주의·위험 사업이 없습니다.')).toBeInTheDocument()
  })

  it('API 오류 시 오류 문구', async () => {
    server.use(http.get('/api/v1/me/work', () => HttpResponse.json({}, { status: 500 })))
    renderPage()
    expect(await screen.findByText('내 업무를 불러오지 못했습니다.')).toBeInTheDocument()
  })
})
