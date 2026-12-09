import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { server } from '@/test/setup'
import { WeeklyReportModal } from './WeeklyReportModal'

function renderModal() {
  const qc = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  render(<QueryClientProvider client={qc}><WeeklyReportModal onClose={vi.fn()} /></QueryClientProvider>)
}

describe('WeeklyReportModal', () => {
  it('마크다운 초안을 보여 주고 복사한다', async () => {
    const user = userEvent.setup()
    const writeText = vi.spyOn(navigator.clipboard, 'writeText').mockResolvedValue()
    renderModal()
    const pre = await screen.findByLabelText('보고서 마크다운')
    expect(pre).toHaveTextContent('# 주간 보고 2026-W49')
    expect(pre).toHaveTextContent('- 가상 조용한 사업')
    await user.click(screen.getByRole('button', { name: '복사' }))
    expect(writeText).toHaveBeenCalledWith(expect.stringContaining('## 가상 사업'))
    expect(screen.getByRole('status')).toHaveTextContent('복사했습니다')
  })

  it('주차를 고르면 week 파라미터로 다시 요청', async () => {
    const weeks: (string | null)[] = []
    server.use(http.get('/api/v1/weekly-report', ({ request }) => {
      weeks.push(new URL(request.url).searchParams.get('week'))
      return HttpResponse.json({ week: 'x', markdown: '# x', submittedCount: 0, missingProjects: [] })
    }))
    renderModal()
    await screen.findByLabelText('보고서 마크다운')
    const input = screen.getByLabelText('주차')
    await userEvent.setup().type(input, '2026-W48')
    await vi.waitFor(() => expect(weeks).toContain('2026-W48'))
    expect(weeks[0]).toBeNull()
  })
})
