import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { server } from '@/test/setup'
import { location, renderProjectPage } from '@/test/renderPage'
import { timelineFixture } from '@/test/handlers/recordHandlers'
import { TimelinePage } from './index'

const renderTimeline = (q = '') => renderProjectPage('/projects/:projectId/timeline', <TimelinePage />, `/projects/1/timeline${q}`)

function captureUrls() {
  const urls: URL[] = []
  server.use(http.get('/api/v1/projects/1/timeline', ({ request }) => {
    urls.push(new URL(request.url))
    return HttpResponse.json(timelineFixture)
  }))
  return urls
}

describe('TimelinePage', () => {
  it('날짜별로 묶고, 사유·작성자·근거 문서, 변경 전·후 펼치기', async () => {
    const user = userEvent.setup()
    renderTimeline()
    const day = await screen.findByRole('region', { name: '2026.11.20' })
    expect(within(day).getAllByRole('listitem')).toHaveLength(2)
    expect(within(day).getByText('응답 속도 기준 충족')).toBeInTheDocument()
    expect(within(day).getByRole('link', { name: /가상 성능 검토서/ })).toHaveAttribute('href', 'https://wiki.example.local/perf')

    await user.click(within(day).getByRole('button', { name: '변경 전·후 보기' }))
    expect(within(day).getByText('decision: 가상 솔루션 A 채택')).toBeInTheDocument()
    expect(within(day).getByText('decision: 가상 솔루션 B로 변경')).toBeInTheDocument()
    expect(screen.getByText('3건')).toBeInTheDocument()
  })

  it('URL 필터를 API로: 주요만, 유형 묶음은 types를 반복 키로', async () => {
    const urls = captureUrls()
    renderTimeline('?major=1&groups=decision,issue&q=협약')
    await screen.findByRole('region', { name: '2026.11.20' })
    const u = urls.at(-1)!
    expect(u.searchParams.get('major')).toBe('true')
    expect(u.searchParams.getAll('types')).toEqual(expect.arrayContaining(['DECISION', 'ISSUE_RESOLVED']))
    expect(u.search).not.toContain('types%5B%5D')
    expect(u.searchParams.get('q')).toBe('협약')
  })

  it('유형 칩을 누르면 URL에 남는다', async () => {
    const user = userEvent.setup()
    renderTimeline()
    await screen.findByRole('region', { name: '2026.11.20' })
    await user.click(screen.getByRole('button', { name: '일정' }))
    expect(location.search).toContain('groups=schedule')
    expect(screen.getByRole('button', { name: '일정' })).toHaveAttribute('aria-pressed', 'true')
  })

  it('결과가 없으면 빈 상태', async () => {
    server.use(http.get('/api/v1/projects/1/timeline', () => HttpResponse.json({ items: [], total: 0, page: 0, size: 50 })))
    renderTimeline()
    expect(await screen.findByText('조건에 맞는 이벤트가 없습니다.')).toBeInTheDocument()
  })
})
