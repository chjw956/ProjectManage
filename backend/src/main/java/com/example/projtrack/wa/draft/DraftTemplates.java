package com.example.projtrack.wa.draft;

import com.example.projtrack.wa.WaProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 증적 기안 양식 두 개를 서버 시작 때 읽고 검사한다 (결정 C-11·C-33). 틀리면 시작하지 않는다.
 * {@code wa.draft.template-dir}의 같은 이름 파일이 있으면 그것을, 없으면 jar 안 {@code wa-templates/}를 쓴다.
 */
@Slf4j
@Component
public class DraftTemplates {

    private final DraftTemplate gov;
    private final DraftTemplate internal;

    public DraftTemplates(WaProperties props) {
        this.gov = load("gov", props.draftTemplateDir());
        this.internal = load("internal", props.draftTemplateDir());
    }

    /** 사업 유형별 양식: 정부사업 {@code gov}, 그 외 {@code internal} */
    public DraftTemplate forType(String projectType) {
        return "GOV".equals(projectType) ? gov : internal;
    }

    private static DraftTemplate load(String name, String dir) {
        String file = name + ".html";
        try {
            if (dir != null) {
                Path p = Path.of(dir, file);
                if (Files.isRegularFile(p)) {
                    log.info("WA 증적 기안 양식: {}", p);
                    return DraftTemplate.parse(name, Files.readString(p, StandardCharsets.UTF_8));
                }
                log.warn("WA 증적 기안 양식 폴더에 {}가 없어 기본본을 씁니다: {}", file, dir);
            }
            try (InputStream in = new ClassPathResource("wa-templates/" + file).getInputStream()) {
                return DraftTemplate.parse(name, new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }
        } catch (IOException e) {
            throw new IllegalStateException("WA 증적 기안 양식을 읽지 못했습니다: " + file, e);
        }
    }
}
