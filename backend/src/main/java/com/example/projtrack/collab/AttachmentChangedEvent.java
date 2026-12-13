package com.example.projtrack.collab;

/**
 * 첨부를 붙이거나 뗀 뒤 같은 트랜잭션 안에서 발행한다 (동기 리스너가 예외를 던지면 함께 롤백).
 * 증빙 체크리스트가 파일 유무로 상태를 맞추는 데 쓴다 (slice-evidence.md §D).
 */
public record AttachmentChangedEvent(Long projectId, String targetType, Long targetId, boolean added) {}
