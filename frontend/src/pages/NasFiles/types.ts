export interface ProjectFolderResponse {
  folderId: number
  projectId: number
  label: string
  nasPath: string
  description: string | null
  sortOrder: number
  /** 예산 자료 폴더: 아래 파일 문단은 예산 금액 권한자만 챗봇 검색 (Q-5) */
  amountSensitive?: boolean
}

/** NAS 파일 정보 (백엔드 NasFileInfo). path = NAS 전체 경로 */
export interface NasFileInfo {
  name: string
  fileKey: string
  size: number
  lastModified: string
  extension: string
  path: string
}

export interface CreateFileRequest {
  name: string
  type: 'xlsx' | 'docx'
}
