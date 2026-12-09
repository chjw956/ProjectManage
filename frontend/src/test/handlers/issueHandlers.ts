import { HttpResponse, http } from 'msw'
import { openIssuesFixture } from '../fixtures/issues'
import { closedIssueFixture } from './recordHandlers'

export const issueHandlers = [
  http.get('/api/v1/projects/:projectId/issues', ({ params, request }) => {
    if (params.projectId !== '1') return HttpResponse.json([])
    const status = new URL(request.url).searchParams.get('status') ?? 'open'
    if (status === 'closed') return HttpResponse.json([closedIssueFixture])
    if (status === 'all') return HttpResponse.json([...openIssuesFixture, closedIssueFixture])
    return HttpResponse.json(openIssuesFixture)
  }),
]
