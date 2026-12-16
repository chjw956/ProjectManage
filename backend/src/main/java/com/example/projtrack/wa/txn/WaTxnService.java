package com.example.projtrack.wa.txn;

import com.example.projtrack.auth.BudgetAmountMasker;
import com.example.projtrack.auth.ProjectAccessChecker;
import com.example.projtrack.wa.WaGuard;
import com.example.projtrack.wa.WaProperties;
import com.example.projtrack.wa.WaUnavailableException;
import com.example.projtrack.wa.card.CardMatch;
import com.example.projtrack.wa.card.WaCard;
import com.example.projtrack.wa.card.WaCardRepository;
import com.example.projtrack.wa.client.WaClientException;
import com.example.projtrack.wa.sync.WaSyncService;
import com.example.projtrack.wa.web.WaDtos.WaStatusResponse;
import com.example.projtrack.wa.web.WaDtos.WaSyncResult;
import com.example.projtrack.wa.web.WaDtos.WaTxnListResponse;
import com.example.projtrack.wa.web.WaDtos.WaTxnResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 사업의 법인카드 거래 보기·현황·지금 가져오기 (slice-wa.md §H-1·§H-2, WA-a).
 *
 * <ul>
 *   <li>거래는 사업에 등록한 활성 카드(뒤 4자리 + 소지자)의 것만 보인다. 같은 카드를 여러 사업에 등록하면 모두에 보인다 (C-2)</li>
 *   <li>아직 사업이 정해지지 않은(미매칭) 거래는 <b>활성 PM</b>(사업 카드 전체)과 <b>카드 소지자</b>(자기 카드)만 본다</li>
 *   <li>금액: 예산 금액 권한자, 또는 자기 카드 거래 (결정 C-13). 그 외 null</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WaTxnService {

    static final int LIMIT = 500;
    private static final Set<String> STATUSES = Set.of("PENDING", "APPROVED", "REJECTED", "CANCELED");

    private final ProjectAccessChecker access;
    private final WaGuard guard;
    private final WaProperties props;
    private final WaCardRepository cards;
    private final WaTxnStore store;
    private final WaSyncService sync;

    @Transactional(readOnly = true)
    public WaStatusResponse status(Long projectId) {
        access.checkRead(projectId);
        WaGuard.ProjectState s = guard.requireNotSecret(projectId);
        List<WaCard> active = cards.findByProjectIdAndActiveTrue(projectId);
        boolean pm = access.isActivePm(projectId);
        Long me = access.requireActiveUser().userId();
        boolean holder = active.stream().anyMatch(c -> me.equals(c.getHolderUserId()));
        boolean writable = guard.enabled() && !s.archived();
        OffsetDateTime last = rows(projectId, active).stream().map(Matched::row).map(WaTxnStore.Row::syncedAt)
            .filter(Objects::nonNull).max(Comparator.naturalOrder()).orElse(null);
        return new WaStatusResponse(guard.enabled(), writable && pm, writable && (pm || holder), active.size(), last);
    }

    @Transactional(readOnly = true)
    public WaTxnListResponse list(Long projectId, String status, Long cardId) {
        access.checkRead(projectId);
        guard.requireNotSecret(projectId);
        guard.requireEnabled();
        String st = status == null || status.isBlank() ? null : status.strip().toUpperCase(Locale.ROOT);
        if (st != null && !STATUSES.contains(st)) {
            throw new IllegalArgumentException("status는 PENDING·APPROVED·REJECTED·CANCELED 중 하나입니다.");
        }
        Long me = access.requireActiveUser().userId();
        boolean pm = access.isActivePm(projectId);
        List<WaCard> visible = cards.findByProjectIdAndActiveTrue(projectId).stream()
            .filter(c -> pm || me.equals(c.getHolderUserId()))
            .filter(c -> cardId == null || cardId.equals(c.getWaCardId()))
            .toList();
        boolean amountRole = access.canViewBudgetAmount(projectId);
        List<WaTxnResponse> items = rows(projectId, visible).stream()
            .filter(m -> st == null || st.equals(m.row().waStatus()))
            .map(m -> {
                boolean own = me.equals(m.card().getHolderUserId());
                boolean show = amountRole || own;
                var r = m.row();
                return new WaTxnResponse(r.txnId(), r.usedAt(), r.last4(), m.card().getWaCardId(), m.card().label(), r.merchant(),
                    BudgetAmountMasker.won(r.amount(), show), !show, r.waStatus(), r.waDocNo(), r.syncedAt());
            })
            .toList();
        return new WaTxnListResponse(items, !pm);
    }

    /** 지금 가져오기: 활성 PM은 사업 카드 전체, 카드 소지자는 자기 카드만 */
    public WaSyncResult syncNow(Long projectId) {
        access.checkRead(projectId);
        guard.requireNotArchived(guard.requireNotSecret(projectId));
        guard.requireEnabled();
        Long me = access.requireActiveUser().userId();
        boolean pm = access.isActivePm(projectId);
        Set<String> last4s = cards.findByProjectIdAndActiveTrue(projectId).stream()
            .filter(c -> pm || me.equals(c.getHolderUserId()))
            .map(WaCard::getLast4).collect(Collectors.toSet());
        if (!pm && last4s.isEmpty()) {
            throw new AccessDeniedException("지금 가져오기는 이 사업의 PM과 등록된 카드 소지자만 할 수 있습니다.");
        }
        try {
            return sync.sync(last4s);
        } catch (WaClientException e) {
            log.warn("WA 지금 가져오기 실패: 사업 {}, {}", projectId, e.getMessage());
            throw WaUnavailableException.waError();
        }
    }

    record Matched(WaTxnStore.Row row, WaCard card) {}

    /** 카드들의 거래 (거래마다 처음 맞는 카드 하나) */
    private List<Matched> rows(Long projectId, List<WaCard> cs) {
        if (cs.isEmpty()) return List.of();
        Map<Long, Set<String>> emps = guard.empNos(cs.stream().map(WaCard::getHolderUserId).filter(Objects::nonNull)
            .collect(Collectors.toSet()));
        List<Matched> out = new ArrayList<>();
        for (WaTxnStore.Row r : store.byLast4(cs.stream().map(WaCard::getLast4).collect(Collectors.toSet()), LIMIT)) {
            Optional<WaCard> card = cs.stream().filter(c -> CardMatch.belongs(c.getLast4(), c.getHolderUserId(),
                emps.get(c.getHolderUserId()), r.last4(), r.holderEmpNo(), props.holderInResponse())).findFirst();
            card.ifPresent(c -> out.add(new Matched(r, c)));
        }
        return out;
    }
}
