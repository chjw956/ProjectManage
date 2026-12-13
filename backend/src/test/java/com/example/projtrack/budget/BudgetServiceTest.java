package com.example.projtrack.budget;

import com.example.projtrack.TestcontainersConfiguration;
import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.budget.dto.BudgetDtos;
import com.example.projtrack.history.TimelineService;
import com.example.projtrack.project.ProjectService;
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
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

import static com.example.projtrack.support.AuthFixture.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 예산 집행 현황 (slice-budget.md §A~§C, 결정 B-2·B-3·B-7) */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class BudgetServiceTest {

    @Autowired BudgetService budget;
    @Autowired TimelineService timeline;
    @Autowired ProjectService projectService;
    @Autowired JdbcTemplate jdbc;
    @Autowired Clock clock;
    @PersistenceContext EntityManager em;

    Project p;
    AppUser pm;
    AppUser dev;
    AppUser pmo;
    LocalDate today;

    @BeforeEach
    void setUp() {
        today = LocalDate.now(clock);
        p = project(em, "가상 예산 사업", "INTERNAL", "NORMAL", "D700");
        pm = activeUser(em, "bpm", "D700");
        dev = activeUser(em, "bdev", "D700");
        pmo = user(em, "bpmo", "D999", false, "ACTIVE", "PMO");
        member(em, p, pm, "PM");
        member(em, p, dev, "MEMBER");
        loginAs(pm);
    }

    @AfterEach
    void tearDown() {
        logout();
    }

    static BigDecimal won(long v) { return BigDecimal.valueOf(v); }

    private BudgetDtos.PaymentRequest req(String name, LocalDate planned, Long plannedAmount,
                                          LocalDate actual, Long actualAmount, String reason) {
        return new BudgetDtos.PaymentRequest(name, "ADVANCE", "OWN", planned,
            plannedAmount == null ? null : won(plannedAmount), actual, actualAmount == null ? null : won(actualAmount),
            false, null, null, null, reason, null);
    }

    private BudgetDtos.Payment create(String name, LocalDate planned, long amount) {
        return budget.create(p.getProjectId(), req(name, planned, amount, null, null, null));
    }

    private List<Map<String, Object>> events(String type) {
        em.flush();
        return jdbc.queryForList(
            "SELECT summary, reason, before_state::text AS before_state, after_state::text AS after_state"
                + " FROM timeline_event WHERE project_id = ? AND type = ? ORDER BY event_id",
            p.getProjectId(), type);
    }

    // =========================================================================
    // 권한·마스킹
    // =========================================================================

    @Test
    @DisplayName("PM: 등록은 타임라인에 남지 않고, 금액은 원·백만원으로 보인다")
    void pmCreatesAndSeesAmounts() {
        BudgetDtos.Payment r = create("가상 장비 구매", today.plusDays(10), 416_000_000);

        assertThat(r.amountMasked()).isFalse();
        assertThat(r.plannedAmount()).isEqualByComparingTo(won(416_000_000));
        assertThat(r.plannedMillion()).isEqualByComparingTo(won(416));
        assertThat(r.status()).isEqualTo("PLANNED");
        assertThat(r.timing()).isEqualTo("UNCLASSIFIED");
        assertThat(events("PAYMENT_EXECUTED")).isEmpty();
        assertThat(budget.overview(p.getProjectId(), BudgetService.Filter.NONE).canEdit()).isTrue();
    }

    @Test
    @DisplayName("참여자: 금액은 null(마스킹), 집행률·지연 건수는 보이고, 쓰기는 403 (B-3)")
    void memberSeesRateOnlyAndCannotWrite() {
        budget.create(p.getProjectId(), req("가상 집행", today.minusDays(30), 200_000_000L, today.minusDays(29), 50_000_000L, null));
        create("가상 지연", today.minusDays(1), 100_000_000);
        loginAs(dev);

        BudgetDtos.Overview o = budget.overview(p.getProjectId(), BudgetService.Filter.NONE);

        assertThat(o.amountVisible()).isFalse();
        assertThat(o.canEdit()).isFalse();
        assertThat(o.summary().plannedMillion()).isNull();
        assertThat(o.summary().executedMillion()).isNull();
        assertThat(o.summary().executionRate()).isEqualByComparingTo("16.7");
        assertThat(o.summary().delayed()).isEqualTo(1);
        assertThat(o.items()).allSatisfy(i -> {
            assertThat(i.plannedAmount()).isNull();
            assertThat(i.plannedMillion()).isNull();
            assertThat(i.actualAmount()).isNull();
            assertThat(i.amountMasked()).isTrue();
        });
        assertThat(o.monthly()).allSatisfy(m -> assertThat(m.cumPlannedMillion()).isNull());
        assertThatThrownBy(() -> create("참여자 등록", today, 1)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("PMO(비참여): 금액을 보지만 쓰기는 403 (D-2·D-7)")
    void pmoReadsAmountsButCannotWrite() {
        create("가상 항목", today.plusDays(5), 30_000_000);
        loginAs(pmo);

        BudgetDtos.Overview o = budget.overview(p.getProjectId(), BudgetService.Filter.NONE);

        assertThat(o.amountVisible()).isTrue();
        assertThat(o.summary().plannedMillion()).isEqualByComparingTo(won(30));
        assertThatThrownBy(() -> budget.saveBaseEvent(p.getProjectId(),
            new BudgetDtos.BaseEventRequest("JV 설립", today, null, "사유")))
            .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("다른 사업의 집행 항목 ID → 404")
    void otherProjectPayment() {
        Project other = project(em, "가상 다른 사업", "INTERNAL", "NORMAL", "D700");
        member(em, other, pm, "PM");
        BudgetDtos.Payment x = budget.create(other.getProjectId(), req("남의 항목", today, 1L, null, null, null));

        assertThatThrownBy(() -> budget.get(p.getProjectId(), x.paymentId())).isInstanceOf(NoSuchElementException.class);
        assertThatThrownBy(() -> budget.update(p.getProjectId(), x.paymentId(), req("변경", today, 1L, null, null, "사유")))
            .isInstanceOf(NoSuchElementException.class);
    }

    // =========================================================================
    // 이력 규칙
    // =========================================================================

    @Test
    @DisplayName("실집행 입력(미집행 → 집행)은 사유 없이 PAYMENT_EXECUTED, 요약에 금액이 없다 (B-7)")
    void executeWithoutReason() {
        BudgetDtos.Payment c = create("가상 개조 공사", today.minusDays(3), 416_000_000);

        BudgetDtos.Payment u = budget.update(p.getProjectId(), c.paymentId(),
            req("가상 개조 공사", today.minusDays(3), 416_000_000L, today, 416_000_000L, null));

        assertThat(u.status()).isEqualTo("PAID");
        var ev = events("PAYMENT_EXECUTED");
        assertThat(ev).hasSize(1);
        assertThat((String) ev.get(0).get("summary")).contains("가상 개조 공사", "선금", "집행").doesNotContain("416");
        assertThat(events("PAYMENT_CHANGED")).isEmpty();
    }

    @Test
    @DisplayName("계획일·계획금액 변경은 사유 필수, PAYMENT_CHANGED 요약에 금액 없음")
    void planChangeNeedsReason() {
        BudgetDtos.Payment c = create("가상 용역", today.plusDays(10), 100_000_000);

        assertThatThrownBy(() -> budget.update(p.getProjectId(), c.paymentId(),
            req("가상 용역", today.plusDays(40), 120_000_000L, null, null, " ")))
            .isInstanceOf(IllegalArgumentException.class);

        budget.update(p.getProjectId(), c.paymentId(),
            req("가상 용역", today.plusDays(40), 120_000_000L, null, null, "협력사 일정 변경"));

        var ev = events("PAYMENT_CHANGED");
        assertThat(ev).hasSize(1);
        assertThat((String) ev.get(0).get("summary"))
            .contains("계획일 " + today.plusDays(10) + " → " + today.plusDays(40), "계획금액 변경")
            .doesNotContain("120", "100");
        assertThat(ev.get(0).get("reason")).isEqualTo("협력사 일정 변경");
        assertThat((String) ev.get(0).get("after_state")).contains("120000000");
    }

    @Test
    @DisplayName("이름·주체·결재 문서만 바꾸면 사유 없이 저장되고 기록이 없다")
    void minorEditNoHistory() {
        BudgetDtos.Payment c = create("가상 항목", today.plusDays(10), 10_000_000);

        budget.update(p.getProjectId(), c.paymentId(), new BudgetDtos.PaymentRequest("가상 항목(수정)", "ADVANCE", "JOINT",
            today.plusDays(10), won(10_000_000), null, null, true, "FAKE-1", "https://gw.example.internal/1", "메모", null, null));

        assertThat(events("PAYMENT_CHANGED")).isEmpty();
        assertThat(budget.get(p.getProjectId(), c.paymentId()).executorType()).isEqualTo("JOINT");
    }

    @Test
    @DisplayName("실집행 수정·취소는 사유 필수 (취소하면 예정·지연으로 돌아감)")
    void revisingActualNeedsReason() {
        BudgetDtos.Payment c = budget.create(p.getProjectId(),
            req("가상 집행", today.minusDays(5), 10_000_000L, today.minusDays(4), 10_000_000L, null));

        assertThatThrownBy(() -> budget.update(p.getProjectId(), c.paymentId(),
            req("가상 집행", today.minusDays(5), 10_000_000L, null, null, null)))
            .isInstanceOf(IllegalArgumentException.class);

        BudgetDtos.Payment u = budget.update(p.getProjectId(), c.paymentId(),
            req("가상 집행", today.minusDays(5), 10_000_000L, null, null, "결재 반려로 취소"));

        assertThat(u.status()).isEqualTo("DELAYED");
        assertThat((String) events("PAYMENT_CHANGED").get(0).get("summary")).contains("실집행 취소");
    }

    @Test
    @DisplayName("처음부터 실집행이 있으면 등록 때 PAYMENT_EXECUTED")
    void createPaid() {
        budget.create(p.getProjectId(), req("가상 선지급", today.minusDays(1), 5_000_000L, today.minusDays(1), 5_000_000L, null));
        assertThat(events("PAYMENT_EXECUTED")).hasSize(1);
    }

    @Test
    @DisplayName("실집행일·집행금액 중 하나만 있으면 400, 결재 링크는 http·https만")
    void validation() {
        assertThatThrownBy(() -> budget.create(p.getProjectId(), req("짝 없음", today, 1L, today, null, null)))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> budget.create(p.getProjectId(), new BudgetDtos.PaymentRequest("링크", "ADVANCE", "OWN",
            today, won(1), null, null, false, null, "file:///etc/passwd", null, null, null)))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("삭제는 사유 필수, PAYMENT_DELETED")
    void deleteNeedsReason() {
        BudgetDtos.Payment c = create("가상 삭제 항목", today, 1_000_000);

        assertThatThrownBy(() -> budget.delete(p.getProjectId(), c.paymentId(), ""))
            .isInstanceOf(IllegalArgumentException.class);
        budget.delete(p.getProjectId(), c.paymentId(), "중복 등록");

        assertThat(events("PAYMENT_DELETED")).hasSize(1);
        assertThatThrownBy(() -> budget.get(p.getProjectId(), c.paymentId())).isInstanceOf(NoSuchElementException.class);
    }

    // =========================================================================
    // 기준 이벤트
    // =========================================================================

    @Test
    @DisplayName("기준일 설정·변경·미정은 사유 필수 BASE_EVENT_CHANGED, 이름·메모만 바꾸면 기록 없음. 시기는 다시 계산된다")
    void baseEvent() {
        LocalDate base = today.plusDays(60);
        create("설립 전 항목", today.plusDays(10), 1_000_000);

        assertThatThrownBy(() -> budget.saveBaseEvent(p.getProjectId(),
            new BudgetDtos.BaseEventRequest("JV 설립", base, null, null)))
            .isInstanceOf(IllegalArgumentException.class);
        budget.saveBaseEvent(p.getProjectId(), new BudgetDtos.BaseEventRequest("JV 설립", base, "가정", "이사회 일정 확정"));
        budget.saveBaseEvent(p.getProjectId(), new BudgetDtos.BaseEventRequest("JV 설립 시점", base, "메모만", null));

        BudgetDtos.Overview o = budget.overview(p.getProjectId(), BudgetService.Filter.NONE);
        assertThat(o.baseEvent().name()).isEqualTo("JV 설립 시점");
        assertThat(o.items().get(0).timing()).isEqualTo("BEFORE");

        budget.saveBaseEvent(p.getProjectId(), new BudgetDtos.BaseEventRequest("JV 설립 시점", null, null, "협의 원점"));
        var ev = events("BASE_EVENT_CHANGED");
        assertThat(ev).extracting(e -> (String) e.get("summary")).containsExactly(
            "JV 설립: 미정 → " + base, "JV 설립 시점: " + base + " → 미정");
        assertThat(budget.overview(p.getProjectId(), BudgetService.Filter.NONE).items().get(0).timing())
            .isEqualTo("UNCLASSIFIED");
    }

    // =========================================================================
    // 필터·집계
    // =========================================================================

    @Test
    @DisplayName("필터는 목록·요약·월별에 모두 적용되고, 전체 건수는 필터와 무관")
    void filterAppliesToSummary() {
        create("가상 서버", today.plusDays(10), 100_000_000);
        create("가상 용역", today.plusDays(40), 300_000_000);
        budget.create(p.getProjectId(), new BudgetDtos.PaymentRequest("가상 미지정", "FINAL", null,
            today.plusDays(50), won(50_000_000), null, null, false, null, null, null, null, null));

        BudgetDtos.Overview o = budget.overview(p.getProjectId(), new BudgetService.Filter("서버", null, null, null, null));

        assertThat(o.totalCount()).isEqualTo(3);
        assertThat(o.items()).extracting(BudgetDtos.Payment::name).containsExactly("가상 서버");
        assertThat(o.summary().plannedMillion()).isEqualByComparingTo(won(100));

        BudgetDtos.Overview none = budget.overview(p.getProjectId(), new BudgetService.Filter(null, null, "NONE", null, null));
        assertThat(none.items()).extracting(BudgetDtos.Payment::name).containsExactly("가상 미지정");
        assertThat(none.inputCheck().executorMissing()).isEqualTo(1);
        assertThat(none.summary().plannedMillion()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    // =========================================================================
    // 연동
    // =========================================================================

    @Test
    @DisplayName("타임라인: 금액 권한이 없으면 집행 이벤트 전·후 상태에서 금액이 지워진다 (B-7)")
    void timelineScrubsAmounts() {
        BudgetDtos.Payment c = create("가상 용역", today.plusDays(10), 100_000_000);
        budget.update(p.getProjectId(), c.paymentId(), req("가상 용역", today.plusDays(20), 120_000_000L, null, null, "변경"));
        em.flush();

        var asPm = timeline.list(p.getProjectId(), null, null, List.of("PAYMENT_CHANGED"), null, false, 0, null).items();
        assertThat(asPm.get(0).afterState()).contains("plannedAmount");

        loginAs(dev);
        var asDev = timeline.list(p.getProjectId(), null, null, List.of("PAYMENT_CHANGED"), null, false, 0, null).items();
        assertThat(asDev.get(0).afterState()).doesNotContain("plannedAmount").contains("plannedDate");
        assertThat(asDev.get(0).beforeState()).doesNotContain("100000000");
    }

    @Test
    @DisplayName("상태 신호: 집행 지연 1건 이상 → 주의 '예산 집행 지연 n건'")
    void delayFeedsStatusSignal() {
        create("가상 지연 항목", today.minusDays(1), 1_000_000);
        em.flush();

        var home = projectService.getHome(p.getProjectId());

        assertThat(home.statusSignal().reasons()).contains("예산 집행 지연 1건");
    }
}
