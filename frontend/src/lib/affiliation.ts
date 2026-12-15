import type { AffiliationResponse } from '../api/generated/openAPIDefinition.schemas'

const COMPANY_LABEL: Record<string, string> = { HQ: '본사', SUB: '자회사' }

/**
 * 소속 표시 (V21, 결정 E-14).
 * 본사·자회사 겸직(소속 2개 이상)이면 소속마다 "본사 · 부서", 하나뿐이거나 없으면 부서명만 (지금까지와 같음).
 */
export function affiliationLines(affiliations: AffiliationResponse[] | undefined, deptName?: string): string[] {
  const affs = affiliations ?? []
  if (affs.length <= 1) {
    const dept = affs[0]?.deptName ?? deptName
    return dept ? [dept] : []
  }
  return affs.map((a) => [COMPANY_LABEL[a.company ?? ''] ?? a.company, a.deptName].filter(Boolean).join(' · '))
}

/** 한 줄 표시: 겸직이면 "본사 · A / 자회사 · B" */
export function affiliationText(affiliations: AffiliationResponse[] | undefined, deptName?: string): string {
  return affiliationLines(affiliations, deptName).join(' / ')
}
