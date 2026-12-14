import { describe, expect, it } from 'vitest'
import { affiliationLines, affiliationText } from './affiliation'

describe('affiliation', () => {
  it('소속이 없거나 하나면 부서명만', () => {
    expect(affiliationLines(undefined, '가상부서')).toEqual(['가상부서'])
    expect(affiliationLines([], undefined)).toEqual([])
    expect(affiliationLines([{ company: 'HQ', deptName: '가상개발팀' }], '다른값')).toEqual(['가상개발팀'])
  })

  it('겸직이면 본사·자회사를 모두 표시', () => {
    const affs = [
      { company: 'HQ', deptName: '가상개발팀' },
      { company: 'SUB', deptName: '가상개발P' },
    ]
    expect(affiliationLines(affs, '가상개발팀')).toEqual(['본사 · 가상개발팀', '자회사 · 가상개발P'])
    expect(affiliationText(affs)).toBe('본사 · 가상개발팀 / 자회사 · 가상개발P')
  })
})
