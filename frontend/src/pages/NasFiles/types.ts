export interface ProjectFolderResponse {
  folderId: number
  projectId: number
  label: string
  nasPath: string
  description: string | null
  sortOrder: number
}

export interface NasFileInfo {
  name: string
  fileKey: string
  size: number
  lastModified: string
  extension: string
}

export interface OnlyOfficeConfig {
  documentType: string
  document: {
    fileType: string
    key: string
    url: string
    title: string
  }
  editorConfig: {
    mode: string
    callbackUrl: string
  }
  /** 서버가 설정을 서명한 JWT. DocEditor 설정에 그대로 넘긴다 (비밀키 미설정 시 null) */
  token?: string | null
}

export interface CreateFileRequest {
  name: string
  type: 'xlsx' | 'docx'
}
