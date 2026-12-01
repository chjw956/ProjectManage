import { HttpResponse, http } from 'msw'
import type {
  AccessGrantResponse, MeResponse, MyWorkResponse, NotificationResponse, UserSummary,
} from '@/api/generated/model'

/** 기본 로그인 사용자: 김민준(ERP PM). 테스트에서 server.use로 바꿔 쓴다 */
export const meFixture: MeResponse = {
  userId: 1, username: 'kminj', displayName: '김민준', deptName: '디지털혁신팀',
  deptHead: false, employmentStatus: 'ACTIVE', roles: [],
}

export const pmoMeFixture: MeResponse = {
  userId: 7, username: 'yoonsj', displayName: '윤서준', deptName: '연구지원팀',
  deptHead: false, employmentStatus: 'ACTIVE', roles: ['PMO'],
}

export const notificationsFixture: NotificationResponse[] = [
  { notificationId: 1, projectId: 1, type: 'TASK_ASSIGNED', message: "'통합 테스트 계획 수립' 업무의 담당자로 지정되었습니다.",
    createdAt: new Date().toISOString(), readAt: undefined },
  { notificationId: 2, projectId: 3, type: 'ACCESS_REQUESTED', message: "'가상 기밀 사업' 기밀 사업 열람 요청: 윤서준 (7일)",
    createdAt: new Date().toISOString(), readAt: undefined },
  { notificationId: 3, projectId: 1, type: 'MEMBER_ADDED', message: "'차세대 ERP' 사업에 참여자(으)로 추가되었습니다.",
    createdAt: '2026-11-01T09:00:00+09:00', readAt: '2026-11-01T10:00:00+09:00' },
]

export const myWorkFixture: MyWorkResponse = {
  assigned: [
    { taskId: 11, projectId: 1, projectName: '차세대 ERP 구축 프로젝트', processName: '개발', name: '지난 업무',
      status: 'IN_PROGRESS', progress: 50, dueDate: '2026-11-28', dDay: 4, delayed: true },
    { taskId: 12, projectId: 1, projectName: '차세대 ERP 구축 프로젝트', processName: '테스트', name: '곧 마감 업무',
      status: 'PENDING', progress: 0, dueDate: '2026-12-05', dDay: -3, delayed: false },
    { taskId: 13, projectId: 2, projectName: 'AI 기반 공정 최적화', processName: '분석', name: '여유 있는 업무',
      status: 'PENDING', progress: 10, dueDate: '2027-01-30', dDay: -59, delayed: false },
  ],
  dueSoon: [
    { taskId: 11, projectId: 1, projectName: '차세대 ERP 구축 프로젝트', processName: '개발', name: '지난 업무',
      status: 'IN_PROGRESS', progress: 50, dueDate: '2026-11-28', dDay: 4, delayed: true },
    { taskId: 12, projectId: 1, projectName: '차세대 ERP 구축 프로젝트', processName: '테스트', name: '곧 마감 업무',
      status: 'PENDING', progress: 0, dueDate: '2026-12-05', dDay: -3, delayed: false },
  ],
  pmRisks: [{ projectId: 1, projectName: '차세대 ERP 구축 프로젝트', status: 'CAUTION', reasons: ['열린 상급 이슈 1건'] }],
}

export const grantsFixture: AccessGrantResponse[] = [
  { grantId: 5, projectId: 1, granteeUserId: 7, granteeName: '윤서준', requestedReason: '분기 점검',
    requestedDays: 7, status: 'REQUESTED', active: false },
]

export const usersFixture: UserSummary[] = [
  { userId: 5, username: 'jungha', displayName: '정하늘', deptName: '품질팀', rankName: '선임' },
]

export const collabHandlers = [
  http.get('/api/v1/me', () => HttpResponse.json(meFixture)),
  http.get('/api/v1/notifications', () => HttpResponse.json(notificationsFixture)),
  http.patch('/api/v1/notifications/read-all', () => new HttpResponse(null, { status: 204 })),
  http.patch('/api/v1/notifications/:id/read', () => new HttpResponse(null, { status: 204 })),
  http.get('/api/v1/me/work', () => HttpResponse.json(myWorkFixture)),
  http.get('/api/v1/projects/:projectId/access-grants', () => HttpResponse.json([])),
  http.get('/api/v1/users', () => HttpResponse.json(usersFixture)),
]
