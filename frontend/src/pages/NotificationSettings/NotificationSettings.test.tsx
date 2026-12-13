import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'
import { NotificationSettingsPage } from './index'

function renderPage() {
  const qc = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return render(
    <QueryClientProvider client={qc}>
      <MemoryRouter><NotificationSettingsPage /></MemoryRouter>
    </QueryClientProvider>,
  )
}

describe('NotificationSettingsPage', () => {
  it('유형별 메일·메신저 설정을 보여 주고, 잠긴 칸·꺼진 채널은 바꿀 수 없다', async () => {
    renderPage()
    expect(await screen.findByLabelText('의무 일정 기한 메일')).toBeDisabled()
    expect(screen.getByText('필수')).toBeInTheDocument()
    expect(screen.getByLabelText('멘션 메일')).toBeChecked()
    expect(screen.getByLabelText('멘션 메신저')).toBeDisabled()   // 메신저 채널 사용 안 함
    expect(screen.getByText('(사용 안 함)')).toBeInTheDocument()
    expect(screen.getByLabelText('관찰 중 새 댓글 메일')).not.toBeChecked()
  })

  it('메일 수신을 끄면 서버 응답으로 바뀐다', async () => {
    renderPage()
    const mention = await screen.findByLabelText('멘션 메일')
    await userEvent.click(mention)
    expect(await screen.findByLabelText('멘션 메일')).not.toBeChecked()
  })
})
