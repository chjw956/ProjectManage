/**
 * 그룹웨어 증적 기안 API를 브라우저에서 부른다 (slice-wa.md 결정 C-26).
 *
 * 그룹웨어는 사용자 PC에서 실행 중인 그룹웨어의 쿠키로 SSO 인증하므로 플랫폼 서버가 아니라 브라우저가 부른다.
 * 플랫폼 axios 인스턴스(기준 경로·CSRF 헤더)를 쓰지 않고 fetch로 쿠키를 실어 보낸다.
 * 성공 판정(C-30): 2xx이고 본문 `success`가 false가 아님. 응답에서 문서 번호를 추측하지 않는다.
 */
export type GroupwareDraftResult = { ok: true } | { ok: false; error: string }

export async function sendGroupwareDraft(
  url: string,
  body: { empNo: string; originId: string; html: string },
  timeoutMs = 30_000,
): Promise<GroupwareDraftResult> {
  const controller = new AbortController()
  const timer = setTimeout(() => controller.abort(), timeoutMs)
  try {
    const res = await fetch(url, {
      method: 'POST',
      credentials: 'include',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ empNo: body.empNo, originId: Number(body.originId) || body.originId, html: body.html }),
      signal: controller.signal,
    })
    const text = await res.text().catch(() => '')
    let parsed: unknown = null
    try { parsed = text ? JSON.parse(text) : null } catch { parsed = null }
    const message = parsed && typeof parsed === 'object' && 'message' in parsed ? String((parsed as { message: unknown }).message) : ''
    if (!res.ok) return { ok: false, error: `그룹웨어가 ${res.status} 오류를 돌려줬습니다.${message ? ` ${message}` : ''}` }
    if (parsed && typeof parsed === 'object' && (parsed as { success?: unknown }).success === false) {
      return { ok: false, error: `그룹웨어가 기안을 거부했습니다.${message ? ` ${message}` : ''}` }
    }
    return { ok: true }
  } catch (e) {
    const aborted = e instanceof DOMException && e.name === 'AbortError'
    return {
      ok: false,
      error: aborted
        ? '그룹웨어 응답이 없습니다. 그룹웨어에 기안이 올라갔는지 확인한 뒤 처리하세요.'
        : '그룹웨어에 연결하지 못했습니다. 이 PC에서 그룹웨어가 실행 중인지 확인하세요.',
    }
  } finally {
    clearTimeout(timer)
  }
}
