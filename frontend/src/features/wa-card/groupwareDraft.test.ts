import { http, HttpResponse } from 'msw'
import { server } from '@/test/setup'
import { sendGroupwareDraft } from './groupwareDraft'

const URL = 'https://gw.example.internal/fake/budget-draft'
const body = { empNo: 'FAKE-0001', originId: '2897', html: '<p>가상</p>' }

describe('그룹웨어 증적 기안 호출 (C-26·C-30)', () => {
  it('쿠키를 실어 empNo·originId(숫자)·html을 보내고 2xx면 성공', async () => {
    let sent: unknown
    server.use(http.post(URL, async ({ request }) => {
      sent = await request.json()
      return HttpResponse.json({ success: true })
    }))
    const spy = vi.spyOn(globalThis, 'fetch')
    expect(await sendGroupwareDraft(URL, body)).toEqual({ ok: true })
    expect(sent).toEqual({ empNo: 'FAKE-0001', originId: 2897, html: '<p>가상</p>' })
    expect(spy.mock.calls[0][1]).toMatchObject({ method: 'POST', credentials: 'include' })
    spy.mockRestore()
  })

  it('본문이 success:false면 실패, 메시지를 붙인다', async () => {
    server.use(http.post(URL, () => HttpResponse.json({ success: false, message: '양식 오류' })))
    expect(await sendGroupwareDraft(URL, body)).toEqual({ ok: false, error: '그룹웨어가 기안을 거부했습니다. 양식 오류' })
  })

  it('HTTP 오류와 연결 실패를 구분해 안내한다', async () => {
    server.use(http.post(URL, () => HttpResponse.json({ message: '권한 없음' }, { status: 401 })))
    expect(await sendGroupwareDraft(URL, body)).toEqual({ ok: false, error: '그룹웨어가 401 오류를 돌려줬습니다. 권한 없음' })
    server.use(http.post(URL, () => HttpResponse.error()))
    const r = await sendGroupwareDraft(URL, body)
    expect(r.ok).toBe(false)
    expect(!r.ok && r.error).toContain('그룹웨어가 실행 중인지')
  })
})
