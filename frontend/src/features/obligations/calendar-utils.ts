import { addDays, format, parseISO, startOfMonth, startOfWeek } from 'date-fns'

/** "2027-02" → 그 달 1일. 잘못된 값이면 오늘이 있는 달 */
export function monthStart(month: string | null): Date {
  if (month && /^\d{4}-\d{2}$/.test(month)) return parseISO(`${month}-01`)
  return startOfMonth(new Date())
}

/** 캘린더가 그리는 기간(월요일 시작 6주). API 조회 기간으로도 쓴다 */
export function calendarRange(month: Date): { from: string; to: string } {
  const first = startOfWeek(month, { weekStartsOn: 1 })
  return { from: format(first, 'yyyy-MM-dd'), to: format(addDays(first, 41), 'yyyy-MM-dd') }
}
