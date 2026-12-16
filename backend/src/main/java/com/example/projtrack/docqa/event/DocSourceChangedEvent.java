package com.example.projtrack.docqa.event;

/**
 * 사업의 색인 원본이 바뀌었다: 폴더 등록·변경, 문서 저장·새 파일 (slice-evidence-qa.md §A "변경 계기").
 * 커밋 뒤 색인 작업 스레드에서 그 사업을 다시 훑는다. 색인이 꺼져 있으면 아무것도 하지 않는다.
 */
public record DocSourceChangedEvent(Long projectId) {}
