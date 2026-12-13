package com.example.projtrack.gov;

import com.example.projtrack.TestcontainersConfiguration;
import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.budget.BudgetService;
import com.example.projtrack.budget.dto.BudgetDtos;
import com.example.projtrack.gov.dto.GovDtos;
import com.example.projtrack.history.TimelineService;
import com.example.projtrack.project.domain.Project;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

import static com.example.projtrack.support.AuthFixture.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 정부사업 협약·비목 (slice-budget.md §D·§E) */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class GovGrantServiceTest {

    @Autowired GovGrantService grants;
    @Autowired BudgetService budget;
    @Autowired TimelineService timeline;
    @Autowired JdbcTemplate jdbc;
    @PersistenceContext EntityManager em;

    Project p;
    AppUser pm;
    AppUser dev;
    AppUser pmo;

    static final LocalDate START = LocalDate.of(2026, 3, 1);
    static final LocalDate END = LocalDate.of(2027, 2, 28);

    @BeforeEach
    void setUp() {
        p = project(em, "가상 정부 과제", "GOV", "NORMAL", "D710");
        pm = activeUser(em, "gpm", "D710");
        dev = activeUser(em, "gdev", "D710");
        pmo = user(em, "gpmo", "D999", false, "ACTIVE", "PMO");
        member(em, p, pm, "PM");
        member(em, p, dev, "MEMBER");
        loginAs(pm);
    }

    @AfterEach
    void tearDown() {
        logout();
    }

    static BigDecimal won(long v) { return BigDecimal.valueOf(v); }

    private GovDtos.GrantRequest grant(LocalDate end, long gov, String reason) {
        return new GovDtos.GrantRequest("FAKE-0001", "가상전담기관", START, end, won(gov), won(100_000_000), reason);
    }

    private GovDtos.Line line(String name, long amount) {
        return grants.createLine(p.getProjectId(), new GovDtos.LineRequest(name, won(amount), null));
    }

    private BudgetDtos.Payment paid(String name, Long lineId, long amount) {
        return budget.create(p.getProjectId(), new BudgetDtos.PaymentRequest(name, "ADVANCE", "OWN",
            LocalDate.of(2026, 5, 1), won(amount), LocalDate.of(2026, 5, 2), won(amount),
            false, null, null, null, null, lineId));
    }

    private List<Map<String, Object>> events(String type) {
        em.flush();
        return jdbc.queryForList("SELECT summary, reason FROM timeline_event WHERE project_id = ? AND type = ? ORDER BY event_id",
            p.getProjectId(), type);
    }

    @Test
    @DisplayName("사내 사업은 404, 협약이 없는 정부사업은 빈 섹션")
    void govOnly() {
        Project internal = project(em, "가상 사내 사업", "INTERNAL", "NORMAL", "D710");
        member(em, internal, pm, "PM");

        assertThatThrownBy(() -> grants.overview(internal.getProjectId())).isInstanceOf(NoSuchElementException.class);
        GovDtos.Overview o = grants.overview(p.getProjectId());
        assertThat(o.grant()).isNull();
        assertThat(o.lines()).isEmpty();
        assertThat(o.canEditGrant()).isTrue();
        assertThatThrownBy(() -> line("인건비", 1)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("협약 첫 등록은 기록 없음. 기간·금액 변경은 사유 필수 GRANT_CHANGED, 요약에 금액 없음")
    void grantChangeNeedsReason() {
        grants.saveGrant(p.getProjectId(), grant(END, 300_000_000, null));
        assertThat(events("GRANT_CHANGED")).isEmpty();

        assertThatThrownBy(() -> grants.saveGrant(p.getProjectId(), grant(END.plusMonths(6), 350_000_000, " ")))
            .isInstanceOf(IllegalArgumentException.class);
        grants.saveGrant(p.getProjectId(), grant(END.plusMonths(6), 350_000_000, "협약 변경 승인 2026-12-01"));

        var ev = events("GRANT_CHANGED");
        assertThat(ev).hasSize(1);
        assertThat((String) ev.get(0).get("summary"))
            .isEqualTo("협약 변경: 기간 2026-03-01~2027-02-28 → 2026-03-01~2027-08-28, 정부출연금 변경");
        // 과제번호·전담기관만 바꾸면 사유 없이 저장
        grants.saveGrant(p.getProjectId(), new GovDtos.GrantRequest("FAKE-0002", "가상기관2", START, END.plusMonths(6),
            won(350_000_000), won(100_000_000), null));
        assertThat(events("GRANT_CHANGED")).hasSize(1);
    }

    @Test
    @DisplayName("협약: PMO는 저장 가능(관리, D-2), 참여자는 403. 비목: PM만 (PMO·참여자 403)")
    void permissions() {
        loginAs(pmo);
        grants.saveGrant(p.getProjectId(), grant(END, 300_000_000, null));
        assertThatThrownBy(() -> line("인건비", 1)).isInstanceOf(AccessDeniedException.class);

        loginAs(dev);
        assertThatThrownBy(() -> grants.saveGrant(p.getProjectId(), grant(END, 1, "x"))).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> line("인건비", 1)).isInstanceOf(AccessDeniedException.class);
        GovDtos.Overview o = grants.overview(p.getProjectId());
        assertThat(o.canEditGrant()).isFalse();
        assertThat(o.canEditLines()).isFalse();
    }

    @Test
    @DisplayName("비목 집행액은 연결된 집행 항목에서 계산하고, 미연결·합계 불일치를 알려 준다")
    void lineExecution() {
        grants.saveGrant(p.getProjectId(), grant(END, 300_000_000, null));
        GovDtos.Line labor = line("인건비", 150_000_000);
        line("연구재료비", 80_000_000);
        paid("가상 인건비 1월", labor.lineId(), 30_000_000);
        paid("가상 인건비 2월", labor.lineId(), 15_000_000);
        paid("가상 미연결 집행", null, 5_000_000);

        GovDtos.Overview o = grants.overview(p.getProjectId());

        GovDtos.Line row = o.lines().get(0);
        assertThat(row.executedMillion()).isEqualByComparingTo(won(45));
        assertThat(row.remainingMillion()).isEqualByComparingTo(won(105));
        assertThat(row.executionRate()).isEqualByComparingTo("30.0");
        assertThat(row.paidCount()).isEqualTo(2);
        assertThat(o.budgetMillion()).isEqualByComparingTo(won(230));
        assertThat(o.unlinkedCount()).isEqualTo(1);
        assertThat(o.mismatch()).isTrue();   // 230 ≠ 300 + 100
        assertThat(o.grant().totalMillion()).isEqualByComparingTo(won(400));
    }

    @Test
    @DisplayName("참여자: 금액·불일치는 null, 집행률·건수만")
    void memberMasked() {
        grants.saveGrant(p.getProjectId(), grant(END, 300_000_000, null));
        GovDtos.Line labor = line("인건비", 100_000_000);
        paid("가상 집행", labor.lineId(), 25_000_000);
        loginAs(dev);

        GovDtos.Overview o = grants.overview(p.getProjectId());

        assertThat(o.amountVisible()).isFalse();
        assertThat(o.grant().govAmount()).isNull();
        assertThat(o.grant().totalMillion()).isNull();
        assertThat(o.lines().get(0).budget()).isNull();
        assertThat(o.lines().get(0).executedMillion()).isNull();
        assertThat(o.lines().get(0).executionRate()).isEqualByComparingTo("25.0");
        assertThat(o.mismatch()).isNull();
        assertThat(o.executionRate()).isEqualByComparingTo("25.0");
    }

    @Test
    @DisplayName("비목 예산 변경은 사유 필수 BUDGET_CHANGED, 이름만 바꾸면 기록 없음. 금액은 권한 없으면 타임라인에서 지워짐")
    void lineBudgetChange() {
        grants.saveGrant(p.getProjectId(), grant(END, 300_000_000, null));
        GovDtos.Line l = line("인건비", 150_000_000);

        grants.updateLine(p.getProjectId(), l.lineId(), new GovDtos.LineRequest("인건비(참여연구원)", won(150_000_000), null));
        assertThat(events("BUDGET_CHANGED")).isEmpty();
        assertThatThrownBy(() -> grants.updateLine(p.getProjectId(), l.lineId(),
            new GovDtos.LineRequest("인건비(참여연구원)", won(170_000_000), null))).isInstanceOf(IllegalArgumentException.class);
        grants.updateLine(p.getProjectId(), l.lineId(), new GovDtos.LineRequest("인건비(참여연구원)", won(170_000_000), "비목 간 전용"));

        assertThat(events("BUDGET_CHANGED")).extracting(e -> (String) e.get("summary"))
            .containsExactly("비목 인건비(참여연구원): 예산 변경");

        loginAs(dev);
        var items = timeline.list(p.getProjectId(), null, null, List.of("BUDGET_CHANGED"), null, false, 0, null).items();
        assertThat(items.get(0).afterState()).doesNotContain("170000000");
    }

    @Test
    @DisplayName("비목 삭제는 사유 필수, 연결된 집행은 미연결로 돌아간다")
    void deleteLineUnlinks() {
        grants.saveGrant(p.getProjectId(), grant(END, 300_000_000, null));
        GovDtos.Line l = line("인건비", 150_000_000);
        BudgetDtos.Payment x = paid("가상 집행", l.lineId(), 10_000_000);

        assertThatThrownBy(() -> grants.deleteLine(p.getProjectId(), l.lineId(), null)).isInstanceOf(IllegalArgumentException.class);
        grants.deleteLine(p.getProjectId(), l.lineId(), "비목 통합");

        assertThat(budget.get(p.getProjectId(), x.paymentId()).budgetLineId()).isNull();
        assertThat(grants.overview(p.getProjectId()).unlinkedCount()).isEqualTo(1);
        assertThat((String) events("BUDGET_CHANGED").get(0).get("summary")).isEqualTo("비목 인건비 삭제 (연결된 집행 1건은 미연결)");
    }

    @Test
    @DisplayName("집행 항목에는 이 사업 협약의 비목만 연결할 수 있다. 다른 사업 비목 ID는 404")
    void otherProjectLine() {
        Project other = project(em, "가상 다른 과제", "GOV", "NORMAL", "D710");
        member(em, other, pm, "PM");
        grants.saveGrant(other.getProjectId(), grant(END, 1, null));
        GovDtos.Line foreign = grants.createLine(other.getProjectId(), new GovDtos.LineRequest("남의 비목", won(1), null));
        grants.saveGrant(p.getProjectId(), grant(END, 1, null));

        assertThatThrownBy(() -> paid("가상 집행", foreign.lineId(), 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> grants.updateLine(p.getProjectId(), foreign.lineId(),
            new GovDtos.LineRequest("x", won(1), "x"))).isInstanceOf(NoSuchElementException.class);
    }
}
