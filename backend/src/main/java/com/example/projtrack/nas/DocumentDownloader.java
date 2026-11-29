package com.example.projtrack.nas;

import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.URI;

/** OnlyOffice 문서 서버(사내망)에서 저장본을 내려받는다. 테스트에서 교체할 수 있게 분리했다. */
@Component
public class DocumentDownloader {

    private final RestClient client = RestClient.create();

    public byte[] download(URI uri) {
        return client.get().uri(uri).retrieve().body(byte[].class);
    }
}
