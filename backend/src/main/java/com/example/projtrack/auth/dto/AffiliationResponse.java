package com.example.projtrack.auth.dto;

/**
 * 사용자 소속 1개 (V21). 본사·자회사 겸직이면 2개.
 *
 * @param company HQ(본사) | SUB(자회사)
 */
public record AffiliationResponse(String company, String deptName, String rankName) {}
