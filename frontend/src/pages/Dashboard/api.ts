import { useMutation, useQueryClient } from '@tanstack/react-query'
import { axiosInstance } from '@/api/axios-instance'
import { getListProjectsQueryKey } from '@/api/generated/project'
import type { ProjectSummaryResponse } from '@/api/generated/model'

export interface CreateProjectRequest {
  name: string
  type: string   // INTERNAL | GOV
  phase?: string | null
  startDate?: string | null
  endDate?: string | null
  summary?: string | null
  /** 증적자료 폴더 이름 — evidenceFolderPath가 있으면 필수 */
  evidenceFolderLabel?: string | null
  /** 증적자료 폴더 NAS 경로 (선택) */
  evidenceFolderPath?: string | null
  /** 사업 템플릿 (선택). 있으면 startDate(협약 시작일) 필수, endDate가 없으면 템플릿 기본 기간 */
  templateId?: number | null
}

export const createProject = (body: CreateProjectRequest) =>
  axiosInstance<ProjectSummaryResponse>({
    url: '/api/v1/projects',
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    data: body,
  })

export function useCreateProject() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: createProject,
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: getListProjectsQueryKey() })
    },
  })
}
