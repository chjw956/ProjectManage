import { http, HttpResponse } from 'msw'
import type { TemplateDetail, TemplatePreview, TemplateSummary } from '@/api/generated/model'
import type { AdminProjectRow, AdminUserResponse, AuditLogPage, EhrSyncRunResponse, MyAccessGrant } from '@/api/generated/model'

export const adminProjectsFixture: AdminProjectRow[] = [
  { projectId: 1, name: '가상 사내 사업', type: 'INTERNAL', securityLevel: 'NORMAL', ownerDeptName: '가상 1팀',
    pms: [{ userId: 1, displayName: '가상PM' }], status: 'CAUTION', reasons: ['마일스톤 1주 지연'], progress: 45,
    evidenceMissing: undefined, executionRate: 30.7, lastEventDate: '2026-12-01', archived: false, masked: false, canManage: true },
  { projectId: 2, name: '가상 정부과제', type: 'GOV', securityLevel: 'NORMAL', ownerDeptName: '가상 2팀', pms: [],
    status: 'NORMAL', reasons: [], progress: 10, nextObligationDDay: -10, evidenceMissing: 2, lastEventDate: '2026-11-20',
    archived: false, masked: false, canManage: true },
  { projectId: 3, name: '가상 기밀 사업', status: 'NORMAL', pms: [], reasons: [], archived: false, masked: true, canManage: false },
]

export const adminUsersFixture: AdminUserResponse[] = [
  { userId: 1, username: 'kminj', displayName: '김민준', deptName: '디지털혁신팀', employmentStatus: 'ACTIVE', roles: ['SYS_ADMIN'] },
  { userId: 7, username: 'yoonsj', displayName: '윤서준', deptName: '연구지원팀', employmentStatus: 'ACTIVE', roles: ['PMO'] },
]

export const ehrRunsFixture: EhrSyncRunResponse[] = [
  { runId: 2, startedAt: '2026-12-12T02:00:00+09:00', status: 'SUCCESS', dryRun: false, fetchedCount: 12, createdCount: 1,
    updatedCount: 2, revokedCount: 0, deptChangedCount: 1, failedCount: 0, message: '미매칭 1명' },
]

export const auditPageFixture: AuditLogPage = {
  items: [
    { auditId: 9, occurredAt: '2026-12-12T10:00:00+09:00', actorUserId: 7, actorUsername: 'yoonsj', actorName: '윤서준',
      action: 'READ', projectId: 1, projectName: '가상 사내 사업', basis: 'PMO', target: 'GET /api/v1/projects/1' },
    { auditId: 8, occurredAt: '2026-12-11T09:00:00+09:00', actorUserId: 1, actorUsername: 'kminj', actorName: '김민준',
      action: 'ROLE_CHANGED', detail: '{"before":[],"after":["PMO"],"reason":"가상 지정"}' },
  ],
  total: 2, page: 0, size: 50,
}

export const myGrantsFixture: MyAccessGrant[] = [
  { projectName: '가상 기밀 사업', grant: { grantId: 3, projectId: 3, granteeUserId: 7, requestedReason: '분기 점검',
    requestedDays: 7, status: 'APPROVED', decidedByName: '가상PM', decidedAt: '2026-12-02T10:00:00+09:00',
    expiresAt: '2026-12-09T10:00:00+09:00', requestedAt: '2026-12-02T09:00:00+09:00', active: true } },
]

export const templatesFixture: TemplateSummary[] = [
  { templateId: 1, name: '가상 R&D 표준', projectType: 'GOV', defaultMonths: 12, active: true,
    processCount: 1, taskCount: 1, milestoneCount: 1, obligationCount: 1, budgetLineCount: 1 },
  { templateId: 2, name: '가상 사내 표준', projectType: 'INTERNAL', defaultMonths: 6, active: true,
    processCount: 2, taskCount: 0, milestoneCount: 1, obligationCount: 0, budgetLineCount: 0 },
  { templateId: 3, name: '가상 꺼진 템플릿', projectType: 'GOV', defaultMonths: 12, active: false,
    processCount: 0, taskCount: 0, milestoneCount: 0, obligationCount: 0, budgetLineCount: 0 },
]

export const templateDetailFixture: TemplateDetail = {
  templateId: 1, name: '가상 R&D 표준', projectType: 'GOV', defaultMonths: 12, active: true,
  items: [
    { key: '10', kind: 'PROCESS', name: '가상 설계', anchor: 'START', startOffset: 0, endOffset: 59, evidenceTypeIds: [] },
    { key: '11', kind: 'TASK', parentKey: '10', name: '가상 요구 분석', anchor: 'START', startOffset: 0, endOffset: 29, evidenceTypeIds: [] },
    { key: '12', kind: 'MILESTONE', name: '가상 착수 보고', anchor: 'START', startOffset: 30, milestoneType: 'REPORT', evidenceTypeIds: [] },
    { key: '13', kind: 'OBLIGATION', name: '가상 중간보고', anchor: 'START', startOffset: 180, obligationType: 'REPORT', evidenceTypeIds: [7] },
    { key: '14', kind: 'BUDGET_LINE', name: '가상 인건비', anchor: 'START', evidenceTypeIds: [] },
  ],
}

export const templatePreviewFixture: TemplatePreview = {
  start: '2027-03-01', end: '2028-02-29',
  rows: [
    { key: '10', kind: 'PROCESS', name: '가상 설계', start: '2027-03-01', end: '2027-04-29' },
    { key: '13', kind: 'OBLIGATION', name: '가상 중간보고', start: '2027-08-28', end: '2027-08-28' },
  ],
}

export const adminHandlers = [
  http.get('/api/v1/admin/integration-clients', () => HttpResponse.json([
    { id: 'llm-hub', scopes: ['read'], tokenConfigured: true },
  ])),
  http.get('/api/v1/admin/notification-channels', () => HttpResponse.json([
    { channel: 'MAIL', mode: 'log', pending: 0, failed: 2, sent24h: 15, failed24h: 1, lastError: '가상 오류', lastErrorAt: '2026-12-13T09:00:00+09:00' },
    { channel: 'MESSENGER', mode: 'off', pending: 0, failed: 0, sent24h: 0, failed24h: 0, lastError: null, lastErrorAt: null },
  ])),
  http.post('/api/v1/admin/notification-channels/MAIL/test', () => HttpResponse.json({ sent: true, mode: 'smtp', error: null })),
  http.post('/api/v1/admin/notification-channels/:channel/retry-failed', () => HttpResponse.json({ requeued: 2 })),
  http.get('/api/v1/project-templates', ({ request }) => {
    const all = new URL(request.url).searchParams.get('includeInactive') === 'true'
    return HttpResponse.json(all ? templatesFixture : templatesFixture.filter((t) => t.active))
  }),
  http.get('/api/v1/project-templates/:id/preview', () => HttpResponse.json(templatePreviewFixture)),
  http.get('/api/v1/project-templates/:id', () => HttpResponse.json(templateDetailFixture)),
  http.get('/api/v1/admin/projects', () => HttpResponse.json(adminProjectsFixture)),
  http.get('/api/v1/admin/users', () => HttpResponse.json(adminUsersFixture)),
  http.get('/api/v1/admin/ehr-sync/runs', () => HttpResponse.json(ehrRunsFixture)),
  http.get('/api/v1/admin/audit-logs', () => HttpResponse.json(auditPageFixture)),
  http.get('/api/v1/access-grants/mine', () => HttpResponse.json(myGrantsFixture)),
]
