package com.example.projtrack.wa.client;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 메모리 기반 가짜 WA (local·테스트용, {@code wa.client=fake}). 데이터는 전부 가상이다 (가상 가맹점·금액).
 *
 * <ul>
 *   <li>기본 데이터: 카드 {@code 0001}(소지자 E0002·E0003 두 사람 — 뒤 4자리 겹침 시연), {@code 0002}(E0001)</li>
 *   <li>조회할 때마다 그 카드의 가장 오래된 결재 전 거래 하나가 "결재완료"로 바뀐다 (결재 진행 흉내)</li>
 *   <li>테스트는 {@link #reset()}·{@link #add}·{@link #setStatus}·{@link #failNext}로 조절한다</li>
 * </ul>
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "wa.client", havingValue = "fake")
public class FakeWaClient implements WaClient {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private final Clock clock;
    private final List<WaCardTxn> txns = new CopyOnWriteArrayList<>();
    private volatile boolean progress = true;
    private volatile boolean failNext = false;

    public FakeWaClient(Clock clock) {
        this.clock = clock;
        seed();
    }

    @Override
    public synchronized List<WaCardTxn> fetchTransactions(String last4, LocalDate from, LocalDate to) {
        if (failNext) {
            failNext = false;
            throw new WaClientException("가짜 WA 연결 실패");
        }
        if (progress) approveOldestPending(last4);
        List<WaCardTxn> out = new ArrayList<>();
        for (WaCardTxn t : txns) {
            LocalDate d = t.usedOn();
            if (sameCard(t, last4) && !d.isBefore(from) && !d.isAfter(to)) out.add(t);
        }
        log.info("가짜 WA 조회: 카드 {}, {}건", last4, out.size());
        return out;
    }

    /** 테스트용: 데이터를 모두 지우고 결재 진행 흉내를 끈다 */
    public synchronized void reset() {
        txns.clear();
        progress = false;
        failNext = false;
    }

    /** 테스트용: 기본 데이터로 되돌린다 */
    public synchronized void restoreSeed() {
        txns.clear();
        progress = true;
        seed();
    }

    public void add(WaCardTxn t) {
        txns.add(t);
    }

    public synchronized void setStatus(String waKey, String statusCode) {
        txns.replaceAll(t -> waKey.equals(t.waKey()) ? t.withStatus(statusCode) : t);
    }

    /** 테스트용: 다음 조회 한 번을 실패시킨다 */
    public void failNext() {
        failNext = true;
    }

    private void approveOldestPending(String last4) {
        txns.stream()
            .filter(t -> sameCard(t, last4) && !"결재완료".equals(t.statusCode())
                && !"반려".equals(t.statusCode()) && !"취소".equals(t.statusCode()))
            .min(Comparator.comparing(WaCardTxn::usedOn).thenComparing(WaCardTxn::waKey))
            .ifPresent(t -> setStatus(t.waKey(), "결재완료"));
    }

    /** 테스트용: 같은 키 거래의 금액을 바꾼다 (WA에서 금액이 고쳐진 경우) */
    public synchronized void setAmount(String waKey, long amount) {
        txns.replaceAll(t -> waKey.equals(t.waKey()) ? new WaCardTxn(t.waKey(), t.approvalNo(), t.last4(), t.holderEmpNo(),
            t.holderName(), t.usedOn(), t.merchant(), BigDecimal.valueOf(amount), t.vatAmount(), t.currency(), t.statusCode(),
            t.docNo(), t.accountCode(), t.accountName(), t.sapSummary()) : t);
    }

    private void seed() {
        LocalDate now = LocalDate.now(clock.withZone(SEOUL));
        txns.add(txn("FAKE-T-0001", "0001", "E0002", "이서연", now.minusDays(20), "가상 전자부품상가", 1_250_000, "결재완료", "FAKE-WA-A-0101"));
        txns.add(txn("FAKE-T-0002", "0001", "E0002", "이서연", now.minusDays(9), "가상 연구소모품몰", 348_000, "진행중", "FAKE-WA-A-0102"));
        txns.add(txn("FAKE-T-0003", "0001", "E0002", "이서연", now.minusDays(3), "가상 회의실 대여", 220_000, "작성", null));
        txns.add(txn("FAKE-T-0004", "0001", "E0002", "이서연", now.minusDays(1), "가상 택배", 18_500, "반려", "FAKE-WA-A-0104"));
        // 같은 뒤 4자리, 다른 소지자 (C-3·사용자 요청 3번 시연): 소지자가 등록되지 않은 사업에는 들어오지 않는다
        txns.add(txn("FAKE-T-0005", "0001", "E0003", "박태현", now.minusDays(5), "가상 개발도서", 64_000, "결재완료", "FAKE-WA-A-0105"));
        txns.add(txn("FAKE-T-0006", "0002", "E0001", "김민준", now.minusDays(12), "가상 클라우드 크레딧", 990_000, "결재완료", "FAKE-WA-A-0201"));
        txns.add(txn("FAKE-T-0007", "0002", "E0001", "김민준", now.minusDays(2), "가상 세미나 등록", 150_000, "진행중", "FAKE-WA-A-0202"));
    }

    private static WaCardTxn txn(String key, String last4, String emp, String name, LocalDate on, String merchant,
                                 long amount, String status, String docNo) {
        return new WaCardTxn(key, "FAKE-AP-" + key.substring(key.length() - 4), last4, emp, name, on, merchant,
            BigDecimal.valueOf(amount), null, "KRW", status, docNo, "0000000000", "가상 소모품비", null);
    }

    /** 실제 WA처럼 전체 번호로 올 수도 있어 숫자만 남긴 뒤 4자리로 비교한다 */
    private static boolean sameCard(WaCardTxn t, String last4) {
        String digits = t.last4() == null ? "" : t.last4().replaceAll("\\D", "");
        return digits.endsWith(last4);
    }
}
