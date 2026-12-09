import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { server } from '@/test/setup'
import { renderProjectPage } from '@/test/renderPage'
import { WeeklyPage } from './index'

const renderWeekly = () => renderProjectPage('/projects/:projectId/weekly', <WeeklyPage />, '/projects/1/weekly')

describe('WeeklyPage', () => {
  it('이번 주 미작성 표시, 한 일·할 일 없이는 제출 안 함, 제출 본문', async () => {
    let body: Record<string, unknown> | undefined
    server.use(http.put('/api/v1/projects/1/weekly', async ({ request }) => {
      body = await request.json() as Record<string, unknown>
      return HttpResponse.json({ updateId: 2, week: '2026-W49' })
    }))
    const user = userEvent.setup()
    renderWeekly()
    const form = await screen.findByRole('region', { name: '이번 주 업데이트' })
    expect(within(form).getByText('미작성')).toBeInTheDocument()

    await user.click(within(form).getByRole('button', { name: '제출' }))
    expect(within(form).getByText('한 일이나 할 일 중 하나는 적어 주세요')).toBeInTheDocument()
    expect(body).toBeUndefined()

    await user.type(within(form).getByLabelText('이번 주 한 일'), '- 가상 개발 완료')
    await user.type(within(form).getByLabelText(/상태 변경/), '단계 설계 → 개발')
    await user.click(within(form).getByRole('button', { name: '제출' }))
    await vi.waitFor(() => expect(body).toEqual({
      week: '2026-W49', doneText: '- 가상 개발 완료', todoText: '', issuesText: '', statusChange: '단계 설계 → 개발',
    }))
    expect(await within(form).findByRole('status')).toHaveTextContent('저장했습니다')
  })

  it('이번 주 제출본이 있으면 폼에 채워지고 "수정 제출"', async () => {
    server.use(http.get('/api/v1/projects/1/weekly', () => HttpResponse.json({
      currentWeek: '2026-W49', currentWeekStart: '2026-11-30',
      current: { updateId: 3, week: '2026-W49', doneText: '이미 쓴 내용', authorName: '김민준' },
      history: [{ updateId: 3, week: '2026-W49', doneText: '이미 쓴 내용' }],
    })))
    renderWeekly()
    expect(await screen.findByLabelText('이번 주 한 일')).toHaveValue('이미 쓴 내용')
    expect(screen.getByRole('button', { name: '수정 제출' })).toBeInTheDocument()
    expect(screen.getByText('지난 업데이트가 없습니다.')).toBeInTheDocument()
  })

  it('지난 주차 목록, 쓰기 권한이 없으면 폼 대신 안내', async () => {
    server.use(http.get('/api/v1/me', () => HttpResponse.json({ userId: 99, username: 'head', roles: [] })))
    renderWeekly()
    expect(await screen.findByText('- 가상 모듈 검토 요청')).toBeInTheDocument()
    expect(screen.getByText('이번 주 업데이트가 아직 없습니다.')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '제출' })).not.toBeInTheDocument()
  })
})
