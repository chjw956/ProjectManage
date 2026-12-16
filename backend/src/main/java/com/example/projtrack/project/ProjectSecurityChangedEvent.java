package com.example.projtrack.project;

/**
 * 사업 보안등급이 바뀌었다. 같은 트랜잭션 안에서 발행한다 — 기밀 전환 시 증적 색인을 함께 지운다 (slice-evidence-qa.md Q-4).
 */
public record ProjectSecurityChangedEvent(Long projectId, String before, String after) {}
