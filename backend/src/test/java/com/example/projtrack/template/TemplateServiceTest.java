package com.example.projtrack.template;

import com.example.projtrack.TestcontainersConfiguration;
import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.project.ProjectService;
import com.example.projtrack.project.domain.Project;
import com.example.projtrack.project.dto.CreateProjectRequest;
import com.example.projtrack.template.dto.TemplateDtos.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static com.example.projtrack.support.AuthFixture.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 사업 템플릿: 편집(PMO)·적용·사업에서 만들기 (slice-admin.md §E, 결정 A-7·A-8) */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class TemplateServiceTest {

    static final LocalDate START = LocalDate.of(2027, 3, 1);

    @Autowired TemplateService templates;
    @Autowired ProjectService projects;
    @Autowired JdbcTemplate jdbc;
    @PersistenceContext EntityManager em;

    AppUser pmo;
    AppUser user;
    Long contractType;   // 수동 유형(CONTRACT) — 추가 증빙
    Long resultType;     // 의무 일정 기본 유형(RESULT_REPORT)

    @BeforeEach
    void setUp() {
        pmo = user(em, "tpmo", "D760", false, "ACTIVE", "PMO");
        user = activeUser(em, "tuser", "D760");
        contractType = jdbc.queryForObject("SELECT evidence_type_id FROM evidence_type WHERE code = 'CONTRACT'", Long.class);
        resultType = jdbc.queryForObject("SELECT evidence_type_id FROM evidence_type WHERE code = 'RESULT_REPORT'", Long.class);
    }

    @AfterEach
    void tearDown() {
        logout();
    }

    private static TemplateItemSpec item(String key, String kind, String parent, String name, String anchor, Integer so, Integer eo) {
        return new TemplateItemSpec(key, kind, parent, name, null, anchor, so, eo, null, null, List.of());
    }

    private TemplateItemSpec obligation(String key, String name, String anchor, int offset, List<Long> extra) {
        return new TemplateItemSpec(key, "OBLIGATION", null, name, null, anchor, offset, null, null, "REPORT", extra);
    }

    private TemplateDetail govTemplate() {
        loginAs(pmo);
        return templates.create(new TemplateRequest("가상 R&D 표준", "GOV", "가상", 12, true, List.of(
            item("p1", "PROCESS", null, "가상 설계", "START", 0, 59),
            item("t1", "TASK", "p1", "가상 요구 분석", "START", 0, 29),
            item("t2", "TASK", "p1", "가상 상세 설계", "START", 30, 75),
            new TemplateItemSpec("m1", "MILESTONE", null, "가상 착수 보고", null, "START", 14, null, "REPORT", null, List.of()),
            obligation("o1", "가상 중간보고", "START", 180, List.of(contractType)),
            obligation("o2", "가상 성과 보고", "END", 365, List.of()),
            item("b1", "BUDGET_LINE", null, "가상 인건비", "START", null, null))));
    }

    private Long count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }

    @Nested
    @DisplayName("편집 (PMO)")
    class Edit {

        @Test
        @DisplayName("PMO만 만들고 고친다. 감사 로그 TEMPLATE_CHANGED")
        void pmoOnly() {
            loginAs(user);
            assertThatThrownBy(() -> templates.create(new TemplateRequest("x", "GOV", null, 12, true, List.of())))
                .isInstanceOf(AccessDeniedException.class);
            TemplateDetail d = govTemplate();
            assertThat(d.items()).hasSize(7);
            assertThat(count("SELECT count(*) FROM audit_log WHERE actor_user_id = ? AND action = 'TEMPLATE_CHANGED'",
                pmo.getUserId())).isEqualTo(1);
        }

        @Test
        @DisplayName("검증: 사내 템플릿에 의무 일정·비목, 공정 없는 Task, 거꾸로인 오프셋, 의무 일정 외 추가 증빙은 400")
        void validation() {
            loginAs(pmo);
            assertThatThrownBy(() -> templates.create(new TemplateRequest("x", "INTERNAL", null, 12, true,
                List.of(obligation("o", "보고", "START", 10, List.of()))))).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> templates.create(new TemplateRequest("x", "GOV", null, 12, true,
                List.of(item("t", "TASK", "nope", "Task", "START", 0, 1))))).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> templates.create(new TemplateRequest("x", "GOV", null, 12, true,
                List.of(item("p", "PROCESS", null, "공정", "START", 10, 5))))).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> templates.create(new TemplateRequest("x", "GOV", null, 12, true,
                List.of(new TemplateItemSpec("m", "MILESTONE", null, "m", null, "START", 1, null, null, null, List.of(contractType))))))
                .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> templates.create(new TemplateRequest("x", "GOV", null, 0, true, List.of())))
                .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("항목은 통째로 바꾼다 (공정·Task가 있어도), 복제본은 사용 안 함")
        void replaceAndCopy() {
            TemplateDetail d = govTemplate();
            TemplateDetail u = templates.update(d.templateId(), new TemplateRequest(null, null, null, 24, null, List.of(
                item("p", "PROCESS", null, "새 공정", "START", 0, 10),
                item("t", "TASK", "p", "새 Task", "START", 0, 5))));
            assertThat(u.defaultMonths()).isEqualTo(24);
            assertThat(u.items()).extracting(TemplateItemSpec::name).containsExactly("새 공정", "새 Task");
            assertThat(u.items().get(1).parentKey()).isEqualTo(u.items().get(0).key());

            TemplateDetail c = templates.copy(d.templateId());
            assertThat(c.name()).isEqualTo("가상 R&D 표준 (복사본)");
            assertThat(c.active()).isFalse();
            assertThat(c.items()).hasSize(2);

            loginAs(user);
            assertThat(templates.list(true)).extracting(TemplateSummary::templateId)
                .contains(d.templateId()).doesNotContain(c.templateId());
        }

        @Test
        @DisplayName("미리 보기: 기준일·기본 기간으로 날짜, 공정은 Task까지 늘어난다")
        void preview() {
            TemplateDetail d = govTemplate();
            loginAs(user);
            TemplatePreview p = templates.preview(d.templateId(), START, null, null);
            assertThat(p.end()).isEqualTo(LocalDate.of(2028, 2, 29));
            Map<String, TemplatePreviewRow> byName = new java.util.HashMap<>();
            p.rows().forEach(r -> byName.put(r.name(), r));
            assertThat(byName.get("가상 설계").end()).isEqualTo(START.plusDays(75));
            assertThat(byName.get("가상 성과 보고").start()).isEqualTo(LocalDate.of(2029, 2, 28));
            assertThat(byName.get("가상 인건비").start()).isNull();
        }
    }

    @Nested
    @DisplayName("새 사업 등록에 적용")
    class Apply {

        @Test
        @DisplayName("정부사업: 협약 기간·공정·Task·마일스톤·의무 일정(+기본·추가 증빙)·비목(0원)을 만들고 타임라인에 남긴다")
        void gov() {
            TemplateDetail d = govTemplate();
            loginAs(user);
            var created = projects.createProject(new CreateProjectRequest("가상 템플릿 과제", "GOV", null, START, null,
                null, null, null, d.templateId()));
            Project p = created.project();
            Long id = p.getProjectId();
            assertThat(p.getEndDate()).isEqualTo(LocalDate.of(2028, 2, 29));

            assertThat(count("SELECT count(*) FROM task WHERE project_id = ? AND parent_id IS NULL", id)).isEqualTo(1);
            assertThat(jdbc.queryForMap("SELECT planned_start, planned_end FROM task WHERE project_id = ? AND parent_id IS NULL", id))
                .containsEntry("planned_end", java.sql.Date.valueOf(START.plusDays(75)));
            assertThat(count("SELECT count(*) FROM task WHERE project_id = ? AND parent_id IS NOT NULL", id)).isEqualTo(2);
            assertThat(count("SELECT count(*) FROM milestone WHERE project_id = ?", id)).isEqualTo(1);
            Long grantId = count("SELECT grant_id FROM gov_grant WHERE project_id = ?", id);
            assertThat(jdbc.queryForObject("SELECT agreement_end FROM gov_grant WHERE grant_id = ?", LocalDate.class, grantId))
                .isEqualTo(LocalDate.of(2028, 2, 29));
            assertThat(jdbc.queryForObject("SELECT deadline FROM obligation WHERE grant_id = ? AND title = '가상 중간보고'",
                LocalDate.class, grantId)).isEqualTo(START.plusDays(180));
            Long midId = count("SELECT obligation_id FROM obligation WHERE grant_id = ? AND title = '가상 중간보고'", grantId);
            assertThat(jdbc.queryForList("SELECT evidence_type_id FROM evidence_item WHERE target_type = 'OBLIGATION' AND target_id = ?",
                Long.class, midId)).contains(resultType, contractType);
            assertThat(count("SELECT count(*) FROM budget_line WHERE grant_id = ? AND budget = 0", grantId)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT summary FROM timeline_event WHERE project_id = ? AND type = 'TEMPLATE_APPLIED'",
                String.class, id)).isEqualTo("템플릿 '가상 R&D 표준'로 구성: 공정 1 · Task 2 · 마일스톤 1 · 의무 일정 2 · 비목 1");
        }

        @Test
        @DisplayName("시작일 없음, 유형 불일치, 사용 안 함 템플릿은 400")
        void rejects() {
            TemplateDetail d = govTemplate();
            templates.update(d.templateId(), new TemplateRequest(null, null, null, null, null, null));
            TemplateDetail off = templates.copy(d.templateId());
            loginAs(user);
            assertThatThrownBy(() -> projects.createProject(new CreateProjectRequest("x", "GOV", null, null, null, null,
                null, null, d.templateId()))).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> projects.createProject(new CreateProjectRequest("x", "INTERNAL", null, START, null,
                null, null, null, d.templateId()))).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> projects.createProject(new CreateProjectRequest("x", "GOV", null, START, null,
                null, null, null, off.templateId()))).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Nested
    @DisplayName("기존 사업에서 템플릿 만들기 (A-8)")
    class FromProject {

        @Test
        @DisplayName("일정을 협약 시작일 기준 오프셋으로, 종료 뒤 의무 일정은 종료일 기준, 기본 외 증빙은 추가 증빙으로")
        void build() {
            TemplateDetail d = govTemplate();
            loginAs(user);
            Long id = projects.createProject(new CreateProjectRequest("가상 원본 과제", "GOV", null, START, null,
                null, null, null, d.templateId())).project().getProjectId();
            em.flush();

            loginAs(pmo);
            TemplateDetail t = templates.fromProject(id, new TemplateFromProjectRequest(null));
            assertThat(t.name()).isEqualTo("가상 원본 과제 기준 템플릿");
            assertThat(t.active()).isFalse();
            assertThat(t.defaultMonths()).isEqualTo(12);
            Map<String, TemplateItemSpec> byName = new java.util.HashMap<>();
            t.items().forEach(i -> byName.put(i.name(), i));
            assertThat(byName.get("가상 상세 설계")).satisfies(i -> {
                assertThat(i.startOffset()).isEqualTo(30);
                assertThat(i.endOffset()).isEqualTo(75);
            });
            assertThat(byName.get("가상 성과 보고")).satisfies(i -> {
                assertThat(i.anchor()).isEqualTo("END");
                assertThat(i.startOffset()).isEqualTo(365);
            });
            assertThat(byName.get("가상 중간보고").evidenceTypeIds()).containsExactly(contractType);
            assertThat(byName).containsKey("가상 인건비");
        }

        @Test
        @DisplayName("PMO만, 기밀 사업은 안 된다")
        void permission() {
            Project secret = project(em, "가상 기밀 원본", "GOV", "SECRET", "D760");
            Project normal = project(em, "가상 일반 원본", "INTERNAL", "NORMAL", "D760");
            normal.setStartDate(START);
            member(em, normal, user, "PM");
            loginAs(user);
            assertThatThrownBy(() -> templates.fromProject(normal.getProjectId(), null)).isInstanceOf(AccessDeniedException.class);
            loginAs(pmo);
            assertThatThrownBy(() -> templates.fromProject(secret.getProjectId(), null)).isInstanceOf(AccessDeniedException.class);
            assertThat(templates.fromProject(normal.getProjectId(), new TemplateFromProjectRequest("가상 사내 표준")).projectType())
                .isEqualTo("INTERNAL");
        }
    }
}
