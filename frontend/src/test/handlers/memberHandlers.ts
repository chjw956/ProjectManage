import { HttpResponse, http } from 'msw'
import type { MemberResponse } from '@/api/generated/model'

export const membersFixture: MemberResponse[] = [
  { memberId: 1, userId: 1, username: 'kminj', displayName: '김민준', deptName: '디지털혁신팀',
    employmentStatus: 'ACTIVE', role: 'PM', joinedAt: '2026-01-06', active: true },
  { memberId: 2, userId: 3, username: 'parkth', displayName: '박태현', deptName: '개발팀',
    employmentStatus: 'ACTIVE', role: 'MEMBER', joinedAt: '2026-04-01', active: true },
  { memberId: 3, userId: 6, username: 'hanyr', displayName: '한예린', deptName: '개발팀',
    employmentStatus: 'RETIRED', role: 'MEMBER', joinedAt: '2026-02-01', leftAt: '2026-10-31', active: false },
]

export const memberHandlers = [
  http.get('/api/v1/projects/:projectId/members', () => HttpResponse.json(membersFixture)),
]
