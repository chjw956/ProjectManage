import { HttpResponse, http } from 'msw'
import type {
  NotificationSettings,
  AccessGrantResponse, BoardResponse, CommentResponse, MeResponse, MyWorkResponse, NotificationResponse, UserSummary,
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

export const notificationSettingsFixture: NotificationSettings = {
  channels: [{ channel: 'MAIL', available: true }, { channel: 'MESSENGER', available: false }],
  items: [
    { type: 'OBLIGATION_DUE', label: '의무 일정 기한', inApp: true, mail: true, messenger: true, mailLocked: true, messengerLocked: false },
    { type: 'MENTIONED', label: '멘션', inApp: true, mail: true, messenger: true, mailLocked: false, messengerLocked: false },
    { type: 'COMMENT_ADDED', label: '관찰 중 새 댓글', inApp: true, mail: false, messenger: false, mailLocked: false, messengerLocked: false },
  ],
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
  mentions: [{ commentId: 31, projectId: 1, projectName: '차세대 ERP 구축 프로젝트', targetType: 'TASK', targetId: 8,
    targetName: '핵심 모듈 개발', authorName: '박태현', excerpt: '@kminj 검토 부탁드립니다', createdAt: new Date().toISOString() }],
}

export const boardFixture: BoardResponse = {
  cards: [
    { taskId: 6, processId: 1, processName: '분석', name: '예정 카드', status: 'PENDING', progress: 0,
      assigneeUserId: 1, assignee: '김민준', plannedEnd: '2027-01-30', dDay: -40, delayed: false, commentCount: 0, attachmentCount: 0 },
    { taskId: 8, processId: 2, processName: '개발', name: '검토 카드', status: 'REVIEW', priority: 'HIGH', progress: 90,
      assigneeUserId: 3, assignee: '박태현', plannedEnd: '2026-11-30', dDay: 2, delayed: true, commentCount: 2, attachmentCount: 1 },
    { taskId: 9, processId: 2, processName: '개발', name: '완료 카드', status: 'DONE', progress: 100,
      assigneeUserId: 3, assignee: '박태현', plannedEnd: '2026-11-20', dDay: 12, delayed: false, commentCount: 0, attachmentCount: 0 },
  ],
  doneHidden: 3,
}

export const commentsFixture: CommentResponse[] = [
  { commentId: 1, targetType: 'TASK', targetId: 8, author: { userId: 1, username: 'kminj', displayName: '김민준' },
    body: '@parkth 검토 의견 반영 부탁드려요', deleted: false, edited: false, createdAt: '2026-12-01T10:00:00+09:00',
    mentions: [{ userId: 3, username: 'parkth', displayName: '박태현' }] },
  { commentId: 2, targetType: 'TASK', targetId: 8, author: { userId: 3, username: 'parkth', displayName: '박태현' },
    deleted: true, edited: false, createdAt: '2026-12-01T11:00:00+09:00', mentions: [] },
]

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
  // 로그인 방식: 기본은 개발 모드(로그아웃 버튼 없음). 로그인 화면 테스트에서 server.use로 form을 준다
  http.get('/api/auth/config', () => HttpResponse.json({ mode: 'dev' })),
  http.get('/api/v1/me/notification-settings', () => HttpResponse.json(notificationSettingsFixture)),
  http.put('/api/v1/me/notification-settings', async ({ request }) => {
    const body = (await request.json()) as { items: { type: string; channel: string; enabled: boolean }[] }
    const items = notificationSettingsFixture.items!.map((i) => {
      const c = body.items.find((x) => x.type === i.type)
      if (!c) return i
      return c.channel === 'MAIL' ? { ...i, mail: c.enabled } : { ...i, messenger: c.enabled }
    })
    return HttpResponse.json({ ...notificationSettingsFixture, items })
  }),
  http.patch('/api/v1/notifications/read-all', () => new HttpResponse(null, { status: 204 })),
  http.patch('/api/v1/notifications/:id/read', () => new HttpResponse(null, { status: 204 })),
  http.get('/api/v1/me/work', () => HttpResponse.json(myWorkFixture)),
  http.get('/api/v1/projects/:projectId/access-grants', () => HttpResponse.json([])),
  http.get('/api/v1/users', () => HttpResponse.json(usersFixture)),
  http.get('/api/v1/projects/:projectId/board', () => HttpResponse.json(boardFixture)),
  http.get('/api/v1/projects/:projectId/comments', () => HttpResponse.json(commentsFixture)),
  http.get('/api/v1/projects/:projectId/attachments', () => HttpResponse.json([])),
  http.get('/api/v1/projects/:projectId/watchers', () => HttpResponse.json([])),
  http.patch('/api/v1/projects/:projectId/tasks/:taskId/status', () => HttpResponse.json({})),
]
