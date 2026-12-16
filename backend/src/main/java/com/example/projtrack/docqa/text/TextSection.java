package com.example.projtrack.docqa.text;

/**
 * 파일에서 뽑은 본문의 한 구역 (페이지·시트·슬라이드). 위치가 없는 형식은 {@code locator = null}.
 */
public record TextSection(String locator, String text) {}
