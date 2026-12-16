package com.example.projtrack.docqa.text;

/** 검색·표시 단위 문단 (최대 {@link TextChunker#MAX_CHARS}자). {@code seq}는 파일 안 순번(0부터) */
public record TextChunk(int seq, String locator, String content) {}
