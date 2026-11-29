export interface ProjectFolderResponse {
  folderId: number
  projectId: number
  label: string
  nasPath: string
  description: string | null
  sortOrder: number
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
