import { AxiosError, AxiosHeaders } from 'axios'
import { askErrorMessage, docqaLink, highlightSegments, itemLink } from './docqa'

const err = (status: number) => new AxiosError('x', 'ERR', undefined, undefined,
  { status, statusText: '', headers: {}, config: { headers: new AxiosHeaders() }, data: {} })

describe('증적 챗봇 도우미', () => {
  it('강조 조각: 서버 위치대로 자르고 범위 밖·겹침은 버린다', () => {
    expect(highlightSegments('가상 장비 검수조서. 납품일', [{ start: 6, length: 4 }, { start: 12, length: 3 }])).toEqual([
      { text: '가상 장비 ', hit: false }, { text: '검수조서', hit: true }, { text: '. ', hit: false }, { text: '납품일', hit: true },
    ])
    expect(highlightSegments('abc', [{ start: 1, length: 10 }, { start: 1, length: 1 }])).toEqual([
      { text: 'a', hit: false }, { text: 'bc', hit: true },
    ])
    expect(highlightSegments('abc', undefined)).toEqual([{ text: 'abc', hit: false }])
  })

  it('목록 카드 링크: 증빙·의무 일정·비목은 정부사업, 집행은 예산, 파일은 없음 (W-2)', () => {
    expect(itemLink(3, { kind: 'EVIDENCE' })).toBe('/projects/3/gov?tab=evidence')
    expect(itemLink(3, { kind: 'OBLIGATION' })).toBe('/projects/3/gov')
    expect(itemLink(3, { kind: 'BUDGET_LINE' })).toBe('/projects/3/gov?tab=grant')
    expect(itemLink(3, { kind: 'PAYMENT' })).toBe('/projects/3/budget')
    expect(itemLink(3, { kind: 'FILE' })).toBeNull()
  })

  it('오류 안내: 꺼짐·분당 제한·권한', () => {
    expect(askErrorMessage(err(409))).toContain('꺼져')
    expect(askErrorMessage(err(429))).toContain('1분')
    expect(askErrorMessage(err(403))).toContain('쓸 수 없습니다')
    expect(askErrorMessage(new Error('x'))).toContain('잠시 후')
  })

  it('바로가기 링크는 질문을 인코딩한다', () => {
    expect(docqaLink(1, '증빙 누락 보여줘')).toBe('/projects/1/docqa?q=%EC%A6%9D%EB%B9%99%20%EB%88%84%EB%9D%BD%20%EB%B3%B4%EC%97%AC%EC%A4%98')
    expect(docqaLink(1)).toBe('/projects/1/docqa')
  })
})
