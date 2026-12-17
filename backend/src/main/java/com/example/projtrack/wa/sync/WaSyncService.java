package com.example.projtrack.wa.sync;

import com.example.projtrack.wa.WaConfig;
import com.example.projtrack.wa.WaGuard;
import com.example.projtrack.wa.WaProperties;
import com.example.projtrack.wa.card.CardMatch;
import com.example.projtrack.wa.card.WaCard;
import com.example.projtrack.wa.card.WaCardRepository;
import com.example.projtrack.wa.client.WaCardTxn;
import com.example.projtrack.wa.client.WaClient;
import com.example.projtrack.wa.txn.WaPaymentLinker;
import com.example.projtrack.wa.txn.WaTxnStore;
import com.example.projtrack.wa.web.WaDtos.WaSyncResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * WA 카드 사용 내역 수집 (slice-wa.md §C·§I, WA-a).
 *
 * <ul>
 *   <li>활성 카드의 뒤 4자리마다 최근 {@code wa.sync.lookback-days}일을 조회해 거래 키로 저장·갱신한다</li>
 *   <li>뒤 4자리가 같아도 등록된 소지자의 거래가 아니면 저장하지 않는다 (C-3)</li>
 *   <li>카드 전체 번호는 저장하지 않는다 — 숫자만 남겨 뒤 4자리로 자른다 (A-3)</li>
 *   <li>원화(KRW)가 아닌 거래는 저장하지 않는다 (C-17)</li>
 *   <li>WA 값이 바뀐 매칭 거래는 집행 항목을 맞춘다 ({@link WaPaymentLinker}, WA-b)</li>
 *   <li>로그에는 뒤 4자리·건수만 (금액·가맹점 없음, §H-3)</li>
 * </ul>
 */
@Slf4j
@Service
public class WaSyncService {

    private final ObjectProvider<WaClient> client;
    private final WaCardRepository cards;
    private final WaGuard guard;
    private final WaProperties props;
    private final WaTxnStore store;
    private final WaPaymentLinker linker;
    private final Clock clock;
    private final Map<String, String> statusMap;

    public WaSyncService(ObjectProvider<WaClient> client, WaCardRepository cards, WaGuard guard, WaProperties props,
                         WaTxnStore store, WaPaymentLinker linker, Clock clock) {
        this.client = client;
        this.cards = cards;
        this.guard = guard;
        this.props = props;
        this.store = store;
        this.linker = linker;
        this.clock = clock;
        this.statusMap = WaConfig.statusMap(props);
    }

    /** 모든 사업의 활성 카드 (배치). 기밀·보관 사업 카드는 빼고 */
    public WaSyncResult syncAll() {
        Set<String> last4s = cards.findByActiveTrue().stream()
            .filter(c -> {
                WaGuard.ProjectState s = guard.state(c.getProjectId());
                return !s.secret() && !s.archived();
            })
            .map(WaCard::getLast4).collect(Collectors.toCollection(TreeSet::new));
        return sync(last4s);
    }

    /**
     * 주어진 뒤 4자리들을 조회해 저장한다.
     *
     * @throws com.example.projtrack.wa.client.WaClientException WA 호출 실패 (앞에서 처리한 뒤 4자리는 저장된 채로 남는다)
     */
    public WaSyncResult sync(Collection<String> last4s) {
        WaClient wa = client.getIfAvailable();
        if (wa == null || last4s.isEmpty()) return WaSyncResult.empty();
        LocalDate to = LocalDate.now(clock);
        LocalDate from = to.minusDays(props.lookbackDays());
        OffsetDateTime now = OffsetDateTime.now(clock);

        List<WaCard> active = cards.findByLast4InAndActiveTrue(last4s);
        Map<Long, Set<String>> emps = guard.empNos(active.stream().map(WaCard::getHolderUserId)
            .filter(java.util.Objects::nonNull).collect(Collectors.toSet()));

        WaSyncResult total = WaSyncResult.empty();
        for (String last4 : new TreeSet<>(last4s)) {
            long started = System.nanoTime();
            List<WaCardTxn> fetched = wa.fetchTransactions(last4, from, to);
            int created = 0, updated = 0, skipped = 0, unknown = 0, foreign = 0;
            Map<String, Integer> seen = new HashMap<>();
            for (WaCardTxn t : fetched) {
                String txnLast4 = onlyLast4(t.last4());
                boolean mine = active.stream().anyMatch(c -> CardMatch.belongs(c.getLast4(), c.getHolderUserId(),
                    emps.get(c.getHolderUserId()), txnLast4, t.holderEmpNo(), props.holderInResponse()));
                if (!mine) {
                    skipped++;
                    continue;
                }
                String status = t.statusCode() == null ? null : statusMap.get(t.statusCode().strip());
                if (status == null) {
                    unknown++;
                    log.warn("WA 수집: 매핑에 없는 결재 상태 코드 '{}' (카드 {}) — wa.status-mapping에 추가", t.statusCode(), txnLast4);
                    continue;
                }
                if (t.currency() != null && !t.currency().isBlank() && !"KRW".equalsIgnoreCase(t.currency().strip())) {
                    foreign++;
                    log.warn("WA 수집: 원화가 아닌 거래 건너뜀 (카드 {}, 통화 {})", txnLast4, t.currency().strip());
                    continue;
                }
                String key = key(t, txnLast4, seen);
                var r = new WaTxnStore.Wa(key, txnLast4, blank(t.holderEmpNo()), blank(t.holderName()), t.usedOn(),
                    t.merchant() == null || t.merchant().isBlank() ? "(가맹점 없음)" : cut(t.merchant().strip(), 200),
                    won(t.amount()), t.vatAmount() == null ? null : won(t.vatAmount()), status, cut(blank(t.docNo()), 100),
                    cut(blank(t.accountCode()), 20), cut(blank(t.accountName()), 100), cut(blank(t.sapSummary()), 500));
                var res = store.upsert(r, now);
                switch (res.kind()) {
                    case CREATED -> created++;
                    case UPDATED -> {
                        updated++;
                        reconcile(res.txnId());
                    }
                    case UNCHANGED -> { }
                }
            }
            log.info("WA 수집: 카드 {}, 받음 {}건, 새로 {}건, 바뀜 {}건, 소지자 다름 {}건, 상태 모름 {}건, 원화 아님 {}건, {}ms", last4,
                fetched.size(), created, updated, skipped, unknown, foreign, (System.nanoTime() - started) / 1_000_000);
            total = total.plus(new WaSyncResult(1, fetched.size(), created, updated, skipped, unknown, foreign));
        }
        return total;
    }

    /** 숫자만 남겨 뒤 4자리 (전체 번호가 와도 저장하지 않는다, A-3) */
    static String onlyLast4(String raw) {
        String digits = raw == null ? "" : raw.replaceAll("\\D", "");
        if (digits.length() < 4) throw new com.example.projtrack.wa.client.WaClientException("WA 응답의 카드번호 형식이 잘못됐습니다.");
        return digits.substring(digits.length() - 4);
    }

    /**
     * 거래 키 (결정 C-15). 거래 ID가 있으면 그대로(가짜), 없으면 뒤 4자리 + 사용일 + 카드 승인번호.
     * 승인번호도 없으면 (뒤 4자리·사용일·금액·가맹점) 해시, 같은 값이 한 번에 여러 번 오면 순번 (C-4).
     * 전표 신청번호(spno)는 신청 전에 비어 있을 수 있어 키로 쓰지 않는다.
     */
    static String key(WaCardTxn t, String last4, Map<String, Integer> seen) {
        if (t.waKey() != null && !t.waKey().isBlank()) return t.waKey().strip();
        String day = t.usedOn().format(DateTimeFormatter.BASIC_ISO_DATE);
        if (t.approvalNo() != null && !t.approvalNo().isBlank()) {
            return cut("M:" + last4 + ":" + day + ":" + t.approvalNo().strip(), 200);
        }
        String base = "H:" + sha256(last4 + "|" + day + "|" + t.amount().stripTrailingZeros().toPlainString()
            + "|" + (t.merchant() == null ? "" : t.merchant().strip())).substring(0, 40);
        int n = seen.merge(base, 1, Integer::sum);
        return n == 1 ? base : base + "#" + n;
    }

    /** 매칭된 거래의 집행 항목을 맞춘다. 실패해도 수집은 계속한다 */
    private void reconcile(Long txnId) {
        try {
            linker.reconcile(txnId);
        } catch (RuntimeException e) {
            log.warn("WA 수집: 집행 항목 맞추기 실패 (거래 {}): {}", txnId, e.toString());
        }
    }

    /** 원 단위 (SAP는 4000.00처럼 소수 둘째 자리까지 준다) */
    private static BigDecimal won(BigDecimal v) {
        return v.setScale(0, RoundingMode.HALF_UP);
    }

    private static String cut(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }

    private static String sha256(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String blank(String v) {
        return v == null || v.isBlank() ? null : v.strip();
    }
}
