package com.example.projtrack.evidence;

import com.example.projtrack.TestcontainersConfiguration;
import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.budget.BudgetService;
import com.example.projtrack.budget.dto.BudgetDtos;
import com.example.projtrack.collab.AttachmentService;
import com.example.projtrack.evidence.dto.EvidenceDtos;
import com.example.projtrack.gov.GovGrantService;
import com.example.projtrack.gov.ObligationService;
import com.example.projtrack.gov.dto.GovDtos;
import com.example.projtrack.gov.dto.ObligationDtos;
import com.example.projtrack.project.ProjectService;
import com.example.projtrack.project.domain.Project;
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

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.NoSuchElementException;

import static com.example.projtrack.support.AuthFixture.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 증빙 체크리스트 (slice-evidence.md §C~§F, 결정 V-3·V-5·V-6·V-7) */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class EvidenceServiceTest {

    @Autowired EvidenceService evidence;
    @Autowired EvidenceTypeService types;
    @Autowired BudgetService budget;
    @Autowired ObligationService obligations;
    @Autowired GovGrantService grants;
    @Autowired AttachmentService attachments;
    @Autowired ProjectService projects;
    @Autowired JdbcTemplate jdbc;
    @Autowired Clock clock;
    @PersistenceContext EntityManager em;

    Project p;
    AppUser pm;
    AppUser dev;
    AppUser pmo;
    LocalDate today;
    Long lineId;

    @BeforeEach
    void setUp() {
        today = LocalDate.now(clock);
        p = project(em, "가상 증빙 과제", "GOV", "NORMAL", "D730");
        pm = activeUser(em, "epm", "D730");
        dev = activeUser(em, "edev", "D730");
        pmo = user(em, "epmo", "D999", false, "ACTIVE", "PMO");
        member(em, p, pm, "PM");
        member(em, p, dev, "MEMBER");
        loginAs(pm);
        grants.saveGrant(p.getProjectId(), new GovDtos.GrantRequest("FAKE-EV", "가상기관", today.minusMonths(6),
            today.plusMonths(6), BigDecimal.TEN, BigDecimal.ONE, null));
        lineId = grants.createLine(p.getProjectId(), new GovDtos.LineRequest("가상 장비비", BigDecimal.TEN, null)).lineId();
    }

    @AfterEach
    void tearDown() {
        logout();
    }

    private BudgetDtos.Payment payment(String name, LocalDate actual) {
        return budget.create(p.getProjectId(), new BudgetDtos.PaymentRequest(name, "ADVANCE", "OWN", today.minusDays(10),
            new BigDecimal("1000000"), actual, actual == null ? null : new BigDecimal("1000000"), false, null, null, null, null, lineId));
    }

    private List<EvidenceDtos.Item> itemsOf(String type, Long id) {
        return evidence.overview(p.getProjectId(), type, id).items();
    }

    private EvidenceDtos.Item item(String type, Long id, String typeName) {
        return itemsOf(type, id).stream().filter(i -> i.typeName().equals(typeName)).findFirst().orElseThrow();
    }

    private void attach(Long itemId) {
        attachments.add(p.getProjectId(), "EVIDENCE", itemId, "가상 세금계산서", "URL", "https://gw.example.internal/fake/" + itemId);
        em.flush();
    }

    private EvidenceDtos.Item status(Long itemId, String to, String reason) {
        return evidence.changeStatus(p.getProjectId(), itemId, new EvidenceDtos.StatusRequest(to, reason));
    }

    private long events(String type) {
        em.flush();
        return jdbc.queryForObject("SELECT count(*) FROM timeline_event WHERE project_id = ? AND type = ?", Long.class,
            p.getProjectId(), type);
    }

    // =========================================================================
    // 체크리스트 구성 (V-3)
    // =========================================================================

    @Test
    @DisplayName("집행 항목·의무 일정을 등록하면 기본 유형이 미제출로 들어간다. 사내 사업은 없음")
    void autoDefaults() {
        var pay = payment("가상 장비 선금", null);
        var ob = obligations.create(p.getProjectId(), new ObligationDtos.Request("REPORT", "가상 중간보고", today.plusDays(9), null, null));

        assertThat(itemsOf("PAYMENT", pay.paymentId())).extracting(EvidenceDtos.Item::typeName)
            .containsExactly("세금계산서", "거래명세서", "검수조서");
        assertThat(itemsOf("OBLIGATION", ob.obligationId())).extracting(EvidenceDtos.Item::typeName)
            .containsExactly("결과보고서", "회의록");
        assertThat(itemsOf("PAYMENT", pay.paymentId())).allMatch(i -> i.status().equals("MISSING"));

        Project internal = project(em, "가상 사내", "INTERNAL", "NORMAL", "D730");
        member(em, internal, pm, "PM");
        budget.create(internal.getProjectId(), new BudgetDtos.PaymentRequest("가상 사내 집행", "ADVANCE", "OWN", today,
            null, null, null, false, null, null, null, null, null));
        em.flush();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM evidence_item WHERE project_id = ?", Long.class,
            internal.getProjectId())).isZero();
        assertThatThrownBy(() -> evidence.overview(internal.getProjectId(), null, null)).isInstanceOf(NoSuchElementException.class);
    }

    @Test
    @DisplayName("PM이 유형을 더하고 뺀다(중복 400). 참여자는 403. 기본 증빙 넣기는 빠진 것만")
    void addRemoveDefaults() {
        var pay = payment("가상 장비 선금", null);
        Long contract = types.list(false).stream().filter(t -> t.code().equals("CONTRACT")).findFirst().orElseThrow().evidenceTypeId();

        evidence.add(p.getProjectId(), new EvidenceDtos.AddRequest("PAYMENT", pay.paymentId(), contract));
        assertThatThrownBy(() -> evidence.add(p.getProjectId(), new EvidenceDtos.AddRequest("PAYMENT", pay.paymentId(), contract)))
            .isInstanceOf(IllegalArgumentException.class);
        Long invoice = item("PAYMENT", pay.paymentId(), "세금계산서").evidenceItemId();
        evidence.remove(p.getProjectId(), invoice);
        assertThat(itemsOf("PAYMENT", pay.paymentId())).hasSize(3);

        assertThat(evidence.addDefaults(p.getProjectId(), null).added()).isEqualTo(1);

        loginAs(dev);
        assertThatThrownBy(() -> evidence.add(p.getProjectId(), new EvidenceDtos.AddRequest("PAYMENT", pay.paymentId(), contract)))
            .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("집행 항목을 지우면 증빙 항목과 파일 연결도 지운다")
    void deleteTarget() {
        var pay = payment("가상 장비 선금", today.minusDays(1));
        Long itemId = item("PAYMENT", pay.paymentId(), "세금계산서").evidenceItemId();
        attach(itemId);
        budget.delete(p.getProjectId(), pay.paymentId(), "가상 중복 등록");
        em.flush();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM evidence_item WHERE project_id = ?", Long.class, p.getProjectId())).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM document_ref WHERE ref_type = 'EVIDENCE'", Long.class)).isZero();
    }

    // =========================================================================
    // 상태 흐름 (V-7)
    // =========================================================================

    @Nested
    @DisplayName("상태 흐름")
    class Flow {

        Long itemId;

        @BeforeEach
        void item() {
            itemId = EvidenceServiceTest.this.item("PAYMENT", payment("가상 장비 선금", today.minusDays(1)).paymentId(), "세금계산서")
                .evidenceItemId();
        }

        @Test
        @DisplayName("파일 없이 제출 400. 파일을 붙이면 자동 제출, 모두 떼면 미제출. 기록 없음")
        void submitByFile() {
            assertThatThrownBy(() -> status(itemId, "SUBMITTED", null)).isInstanceOf(IllegalArgumentException.class);
            loginAs(dev);
            attach(itemId);
            var submitted = evidence.overview(p.getProjectId(), null, null).items().stream()
                .filter(i -> i.evidenceItemId().equals(itemId)).findFirst().orElseThrow();
            assertThat(submitted.status()).isEqualTo("SUBMITTED");
            assertThat(submitted.fileCount()).isEqualTo(1);

            Long doc = jdbc.queryForObject("SELECT document_id FROM document_ref WHERE ref_type = 'EVIDENCE' AND ref_entity_id = ?",
                Long.class, itemId);
            attachments.remove(p.getProjectId(), "EVIDENCE", itemId, doc);
            em.flush();
            em.clear();
            assertThat(status(itemId, "MISSING", null).status()).isEqualTo("MISSING");
            assertThat(events("EVIDENCE_CHANGED") + events("EVIDENCE_CONFIRMED")).isZero();
        }

        @Test
        @DisplayName("확인완료는 PM·PMO만 EVIDENCE_CONFIRMED, 참여자 403. 되돌림은 사유 필수")
        void confirm() {
            attach(itemId);
            loginAs(dev);
            assertThatThrownBy(() -> status(itemId, "CONFIRMED", null)).isInstanceOf(AccessDeniedException.class);

            loginAs(pmo);
            var confirmed = status(itemId, "CONFIRMED", null);
            assertThat(confirmed.status()).isEqualTo("CONFIRMED");
            assertThat(confirmed.confirmedByName()).isNotNull();
            assertThat(events("EVIDENCE_CONFIRMED")).isEqualTo(1);
            em.flush();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE project_id = ? AND action = 'MANAGE'",
                Long.class, p.getProjectId())).isPositive();

            loginAs(pm);
            assertThatThrownBy(() -> status(itemId, "SUBMITTED", " ")).isInstanceOf(IllegalArgumentException.class);
            var back = status(itemId, "SUBMITTED", "가상 금액 불일치");
            assertThat(back.confirmedByName()).isNull();
            assertThat(events("EVIDENCE_CHANGED")).isEqualTo(1);
        }

        @Test
        @DisplayName("기밀 사업은 PMO가 확인할 수 없다")
        void secretPmo() {
            Project secret = project(em, "가상 기밀 과제", "GOV", "SECRET", "D730");
            member(em, secret, pm, "PM");
            loginAs(pmo);
            assertThatThrownBy(() -> evidence.overview(secret.getProjectId(), null, null)).isInstanceOf(AccessDeniedException.class);
        }

        @Test
        @DisplayName("해당없음은 PM만, 사유 필수 EVIDENCE_CHANGED. 해당없음 → 미제출은 기록 없음")
        void notApplicable() {
            loginAs(dev);
            assertThatThrownBy(() -> status(itemId, "NOT_APPLICABLE", "x")).isInstanceOf(AccessDeniedException.class);
            loginAs(pm);
            assertThatThrownBy(() -> status(itemId, "NOT_APPLICABLE", null)).isInstanceOf(IllegalArgumentException.class);
            var na = status(itemId, "NOT_APPLICABLE", "가상 간이영수증 대체");
            assertThat(na.naReason()).isEqualTo("가상 간이영수증 대체");
            assertThat(na.missing()).isFalse();
            assertThat(status(itemId, "MISSING", null).naReason()).isNull();
            assertThat(events("EVIDENCE_CHANGED")).isEqualTo(1);
        }

        @Test
        @DisplayName("바로 갈 수 없는 이동은 400 (미제출 → 확인완료). 확인완료는 빼거나 마지막 파일을 뗄 수 없다")
        void invalid() {
            assertThatThrownBy(() -> status(itemId, "CONFIRMED", null)).isInstanceOf(IllegalArgumentException.class);
            attach(itemId);
            status(itemId, "CONFIRMED", null);
            assertThatThrownBy(() -> evidence.remove(p.getProjectId(), itemId)).isInstanceOf(IllegalArgumentException.class);
            Long doc = jdbc.queryForObject("SELECT document_id FROM document_ref WHERE ref_type = 'EVIDENCE' AND ref_entity_id = ?",
                Long.class, itemId);
            assertThatThrownBy(() -> attachments.remove(p.getProjectId(), "EVIDENCE", itemId, doc))
                .isInstanceOf(IllegalArgumentException.class);
        }
    }

    // =========================================================================
    // 누락 현황 (§E, V-5)
    // =========================================================================

    @Test
    @DisplayName("누락: 집행된 항목·기한 지난 의무 일정의 미제출만. 비목별 집계, 비목 표·대시보드 배지, 상태 신호에는 없음")
    void missing() {
        payment("가상 계획만", null);                         // 3건 미제출이지만 누락 아님
        payment("가상 집행됨", today.minusDays(2));            // 3건 누락
        obligations.create(p.getProjectId(), new ObligationDtos.Request("REPORT", "가상 지난 보고", today.minusDays(1), null, null)); // 2건 누락
        obligations.create(p.getProjectId(), new ObligationDtos.Request("REPORT", "가상 다음 보고", today.plusDays(30), null, null));
        em.flush();

        var o = evidence.overview(p.getProjectId(), null, null);
        assertThat(o.summary().total()).isEqualTo(10);
        assertThat(o.summary().missing()).isEqualTo(5);
        assertThat(o.summary().obligationMissing()).isEqualTo(2);
        assertThat(o.byLine()).singleElement().satisfies(l -> {
            assertThat(l.lineName()).isEqualTo("가상 장비비");
            assertThat(l.missing()).isEqualTo(3);
        });
        assertThat(o.canEdit()).isTrue();
        assertThat(o.canExport()).isTrue();

        assertThat(grants.overview(p.getProjectId()).lines().getFirst().evidenceMissing()).isEqualTo(3);
        var card = projects.listProjectSummaries().stream()
            .filter(s -> s.project().getProjectId().equals(p.getProjectId())).findFirst().orElseThrow();
        assertThat(card.evidenceMissing()).isEqualTo(5);
        assertThat(card.statusSignal().reasons()).noneMatch(r -> r.contains("증빙"));
    }

    // =========================================================================
    // 내보내기 (§F, V-6)
    // =========================================================================

    @Test
    @DisplayName("CSV: 금액 권한이 없으면 403. PM은 BOM·머리글·금액, 수식처럼 보이는 값은 ' 처리, 감사 로그 EXPORT")
    void export() {
        payment("=HYPERLINK(\"가상\")", today.minusDays(2));
        loginAs(dev);
        assertThatThrownBy(() -> evidence.exportCsv(p.getProjectId())).isInstanceOf(AccessDeniedException.class);

        loginAs(pm);
        String csv = new String(evidence.exportCsv(p.getProjectId()), StandardCharsets.UTF_8);
        assertThat(csv).startsWith("﻿대상,비목,항목명");
        assertThat(csv).contains("\"'=HYPERLINK(\"\"가상\"\") 선금\"").contains("1000000").contains("누락");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE project_id = ? AND action = 'EXPORT'",
            Long.class, p.getProjectId())).isEqualTo(1);
    }

    // =========================================================================
    // 유형 코드표 (§C, D-8)
    // =========================================================================

    @Test
    @DisplayName("유형 등록·수정은 PMO만(감사 로그). 끈 유형은 자동으로 들어가지 않는다")
    void typeTable() {
        assertThatThrownBy(() -> types.create(new EvidenceDtos.TypeRequest("FAKE_X", "가상 유형", null, 1, true)))
            .isInstanceOf(AccessDeniedException.class);

        loginAs(pmo);
        var statement = types.list(false).stream().filter(t -> t.code().equals("STATEMENT")).findFirst().orElseThrow();
        types.update(statement.evidenceTypeId(), new EvidenceDtos.TypeRequest("STATEMENT", "거래명세서", "PAYMENT", null, false));
        types.create(new EvidenceDtos.TypeRequest("FAKE_PHOTO", "가상 현장 사진", "PAYMENT", 99, null));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'EVIDENCE_TYPE_CHANGED'", Long.class))
            .isEqualTo(2);

        loginAs(pm);
        var pay = payment("가상 장비 선금", null);
        assertThat(itemsOf("PAYMENT", pay.paymentId())).extracting(EvidenceDtos.Item::typeName)
            .containsExactly("세금계산서", "검수조서", "가상 현장 사진");
        assertThat(types.list(true)).extracting(EvidenceDtos.Type::code).contains("STATEMENT");
        assertThat(types.list(false)).extracting(EvidenceDtos.Type::code).doesNotContain("STATEMENT");
    }
}
