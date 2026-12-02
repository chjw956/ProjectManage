package com.example.projtrack.collab;

import com.example.projtrack.TestcontainersConfiguration;
import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.nas.InvalidNasPathException;
import com.example.projtrack.nas.domain.ProjectFolder;
import com.example.projtrack.project.domain.Project;
import com.example.projtrack.wbs.TaskService;
import com.example.projtrack.wbs.domain.Task;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.annotation.Transactional;

import static com.example.projtrack.support.AuthFixture.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 첨부 = 원본 링크 (NAS는 그 사업 폴더 아래만) */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class AttachmentServiceTest {

    @Autowired AttachmentService service;
    @Autowired TaskService taskService;
    @PersistenceContext EntityManager em;

    Project p;
    Task task;

    @BeforeEach
    void setUp() {
        p = project(em, "가상 첨부 사업", "INTERNAL", "NORMAL", "D100");
        AppUser pm = activeUser(em, "pm", "D100");
        member(em, p, pm, "PM");
        ProjectFolder f = new ProjectFolder();
        f.setProject(p);
        f.setLabel("증적");
        f.setNasPath("/mnt/nas/가상첨부/증적");
        em.persist(f);
        em.flush();
        loginAs(pm);
        task = taskService.createProcess(p.getProjectId(), "카드", null, null, null, null);
    }

    @AfterEach
    void tearDown() {
        logout();
    }

    @Test
    @DisplayName("NAS 파일(사업 폴더 아래)·URL 첨부 → 목록, 떼면 사라짐")
    void addListRemove() {
        var nas = service.add(p.getProjectId(), "TASK", task.getTaskId(), "회의록", "NAS", "/mnt/nas/가상첨부/증적/회의록.docx");
        var url = service.add(p.getProjectId(), "TASK", task.getTaskId(), "위키", "URL", "https://wiki.internal/page/1");
        assertThat(nas.docType()).isEqualTo("docx");
        assertThat(service.list(p.getProjectId(), "TASK", task.getTaskId())).hasSize(2);

        service.remove(p.getProjectId(), "TASK", task.getTaskId(), url.documentId());
        assertThat(service.list(p.getProjectId(), "TASK", task.getTaskId()))
            .singleElement().satisfies(a -> assertThat(a.title()).isEqualTo("회의록"));
    }

    @Test
    @DisplayName("거부: 사업 폴더 밖 NAS 경로 / 허용 루트 밖 / http·https 아닌 URL")
    void validation() {
        assertThatThrownBy(() -> service.add(p.getProjectId(), "TASK", task.getTaskId(), "x", "NAS", "/mnt/nas/다른사업/a.xlsx"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.add(p.getProjectId(), "TASK", task.getTaskId(), "x", "NAS", "/etc/passwd"))
            .isInstanceOf(InvalidNasPathException.class);
        assertThatThrownBy(() -> service.add(p.getProjectId(), "TASK", task.getTaskId(), "x", "NAS", "/mnt/nas/가상첨부/증적/../../다른/a"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.add(p.getProjectId(), "TASK", task.getTaskId(), "x", "URL", "javascript:alert(1)"))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("쓰기 권한이 없으면(소관 팀장) 첨부 불가, 조회는 가능")
    void permission() {
        loginAs(user(em, "head", "D100", true, "ACTIVE"));
        assertThat(service.list(p.getProjectId(), "TASK", task.getTaskId())).isEmpty();
        assertThatThrownBy(() -> service.add(p.getProjectId(), "TASK", task.getTaskId(), "x", "URL", "https://a"))
            .isInstanceOf(AccessDeniedException.class);
    }
}
