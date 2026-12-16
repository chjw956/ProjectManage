package com.example.projtrack.wa.card;

import com.example.projtrack.auth.ProjectAccessChecker;
import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.auth.repository.AppUserRepository;
import com.example.projtrack.history.HistoryRecorder;
import com.example.projtrack.wa.WaGuard;
import com.example.projtrack.wa.WaProperties;
import com.example.projtrack.wa.web.WaDtos.WaCardRequest;
import com.example.projtrack.wa.web.WaDtos.WaCardResponse;
import com.example.projtrack.wa.web.WaDtos.WaCardUpdateRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;

/**
 * 사업 법인카드 등록·해제 (slice-wa.md §D-1·§G·§H-1). 쓰기는 활성 PM만, 기밀 사업 403(C-9), 보관 사업 읽기 전용.
 * 등록·해제·다시 사용은 타임라인 {@code WA_CARD_CHANGED}, 해제는 사유 필수.
 */
@Service
@RequiredArgsConstructor
public class WaCardService {

    private static final String EVENT = "WA_CARD_CHANGED";

    private final ProjectAccessChecker access;
    private final WaGuard guard;
    private final WaProperties props;
    private final WaCardRepository cards;
    private final AppUserRepository users;
    private final HistoryRecorder history;

    @Transactional(readOnly = true)
    public List<WaCardResponse> list(Long projectId) {
        access.checkRead(projectId);
        guard.requireNotSecret(projectId);
        return cards.findByProjectIdOrderByActiveDescLast4AscWaCardIdAsc(projectId).stream().map(WaCardService::toResponse).toList();
    }

    @Transactional
    public WaCardResponse register(Long projectId, WaCardRequest req) {
        access.checkActivePm(projectId);
        guard.requireNotArchived(guard.requireNotSecret(projectId));
        guard.requireEnabled();

        WaCard card = new WaCard();
        card.setProjectId(projectId);
        card.setLast4(last4(req.last4()));
        if (req.holderUserId() != null) {
            AppUser holder = users.findById(req.holderUserId())
                .filter(u -> "ACTIVE".equals(u.getEmploymentStatus()))
                .orElseThrow(() -> new IllegalArgumentException("카드 소지자는 재직 중인 사용자여야 합니다."));
            if (!guard.isActiveParticipant(projectId, holder.getUserId())) {
                throw new IllegalArgumentException("카드 소지자는 이 사업의 참여자여야 합니다.");
            }
            card.setHolderUserId(holder.getUserId());
            card.setHolderName(holder.getDisplayName());
        } else {
            String name = blankToNull(req.holderName());
            if (name == null) throw new IllegalArgumentException("공용 카드는 소지자 이름을 적어 주세요 (예: 가상팀 공용).");
            if (name.length() > 100) throw new IllegalArgumentException("소지자 이름은 100자 이내입니다.");
            card.setHolderName(name);
        }
        card.setAlias(alias(req.alias()));
        requireNoDuplicate(card, null);

        WaCard saved = cards.save(card);
        history.record(projectId, EVENT, "법인카드 등록: " + saved.label(), null, state(saved), null, "WA_CARD",
            saved.getWaCardId());
        return toResponse(saved);
    }

    @Transactional
    public WaCardResponse update(Long projectId, Long cardId, WaCardUpdateRequest req) {
        access.checkActivePm(projectId);
        guard.requireNotArchived(guard.requireNotSecret(projectId));
        guard.requireEnabled();
        WaCard card = cards.findByWaCardIdAndProjectId(cardId, projectId)
            .orElseThrow(() -> new NoSuchElementException("Card not found: " + cardId));

        if (req.alias() != null) card.setAlias(alias(req.alias())); // 별칭은 이력 없음
        if (req.active() != null && req.active() != card.isActive()) {
            Map<String, Object> before = state(card);
            if (!req.active()) {
                String reason = blankToNull(req.reason());
                if (reason == null) throw new IllegalArgumentException("카드 해제 사유를 입력하세요.");
                card.setActive(false);
                history.record(projectId, EVENT, "법인카드 해제: " + card.label(), before, state(card), reason, "WA_CARD",
                    cardId);
            } else {
                requireNoDuplicate(card, cardId);
                card.setActive(true);
                history.record(projectId, EVENT, "법인카드 다시 사용: " + card.label(), before, state(card),
                    blankToNull(req.reason()), "WA_CARD", cardId);
            }
        }
        return toResponse(card);
    }

    /** 사업 안 활성 카드 겹침 검사 (결정 C-3). 소지자가 응답에 오지 않으면 같은 뒤 4자리는 한 장만 */
    private void requireNoDuplicate(WaCard card, Long selfId) {
        for (WaCard other : cards.findByProjectIdAndActiveTrue(card.getProjectId())) {
            if (Objects.equals(other.getWaCardId(), selfId) || !other.getLast4().equals(card.getLast4())) continue;
            if (!props.holderInResponse()) {
                throw new IllegalArgumentException("뒤 4자리가 같은 카드가 이미 등록되어 있습니다 (" + other.label()
                    + "). WA 응답에 소지자가 없어 같은 뒤 4자리는 한 장만 등록할 수 있습니다.");
            }
            if (Objects.equals(other.getHolderUserId(), card.getHolderUserId())) {
                throw new IllegalArgumentException("이미 등록된 카드입니다: " + other.label());
            }
        }
    }

    private static String last4(String v) {
        String s = v == null ? "" : v.strip();
        if (!s.matches("\\d{4}")) throw new IllegalArgumentException("카드번호는 뒤 4자리 숫자만 입력하세요.");
        return s;
    }

    private static String alias(String v) {
        String s = blankToNull(v);
        if (s != null && s.length() > 100) throw new IllegalArgumentException("별칭은 100자 이내입니다.");
        return s;
    }

    private static String blankToNull(String v) {
        return v == null || v.isBlank() ? null : v.strip();
    }

    private static Map<String, Object> state(WaCard c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("last4", c.getLast4());
        m.put("holder", c.getHolderName());
        m.put("alias", c.getAlias());
        m.put("active", c.isActive());
        return m;
    }

    static WaCardResponse toResponse(WaCard c) {
        return new WaCardResponse(c.getWaCardId(), c.getLast4(), c.getHolderUserId(), c.getHolderName(), c.getAlias(),
            c.isActive(), c.label());
    }
}
