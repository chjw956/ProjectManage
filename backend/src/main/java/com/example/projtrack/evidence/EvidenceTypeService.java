package com.example.projtrack.evidence;

import com.example.projtrack.auth.ProjectAccessChecker;
import com.example.projtrack.auth.audit.AuditRecorder;
import com.example.projtrack.auth.policy.UserContext;
import com.example.projtrack.evidence.domain.EvidenceType;
import com.example.projtrack.evidence.dto.EvidenceDtos;
import com.example.projtrack.evidence.repository.EvidenceTypeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

/**
 * 증빙 유형 코드표 (slice-evidence.md §C, 결정 D-8). 조회는 재직 사용자, 등록·수정은 PMO.
 * 지우지 않고 끈다(기존 체크리스트가 참조). 변경은 감사 로그 EVIDENCE_TYPE_CHANGED.
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class EvidenceTypeService {

    private final EvidenceTypeRepository repo;
    private final ProjectAccessChecker accessChecker;
    private final AuditRecorder auditRecorder;

    public List<EvidenceDtos.Type> list(boolean includeInactive) {
        accessChecker.requireActiveUser();
        return repo.findAllByOrderBySortOrderAscEvidenceTypeIdAsc().stream()
            .filter(t -> includeInactive || t.isActive())
            .map(EvidenceTypeService::toResponse).toList();
    }

    @Transactional
    public EvidenceDtos.Type create(EvidenceDtos.TypeRequest req) {
        UserContext pmo = accessChecker.requirePmo();
        if (repo.existsByCode(req.code())) {
            throw new IllegalArgumentException("이미 있는 코드입니다: " + req.code());
        }
        EvidenceType t = new EvidenceType();
        t.setCode(req.code());
        apply(req, t);
        repo.save(t);
        auditRecorder.event(pmo.userId(), pmo.username(), "EVIDENCE_TYPE_CHANGED", null,
            Map.of("created", snapshot(t)));
        return toResponse(t);
    }

    /** 코드는 바꾸지 않는다 */
    @Transactional
    public EvidenceDtos.Type update(Long typeId, EvidenceDtos.TypeRequest req) {
        UserContext pmo = accessChecker.requirePmo();
        EvidenceType t = repo.findById(typeId)
            .orElseThrow(() -> new NoSuchElementException("Evidence type not found: " + typeId));
        Map<String, Object> before = snapshot(t);
        apply(req, t);
        repo.save(t);
        auditRecorder.event(pmo.userId(), pmo.username(), "EVIDENCE_TYPE_CHANGED", null,
            Map.of("before", before, "after", snapshot(t)));
        return toResponse(t);
    }

    private static void apply(EvidenceDtos.TypeRequest req, EvidenceType t) {
        t.setName(req.name().strip());
        t.setDefaultTarget(req.defaultTarget() == null || req.defaultTarget().isBlank() ? null : req.defaultTarget());
        if (req.sortOrder() != null) t.setSortOrder(req.sortOrder());
        if (req.active() != null) t.setActive(req.active());
        if (req.aliases() != null) {
            String joined = String.join(",", splitAliases(req.aliases()));
            if (joined.length() > 500) throw new IllegalArgumentException("별칭은 합쳐 500자까지입니다.");
            t.setAliases(joined.isEmpty() ? null : joined);
        }
    }

    /** 쉼표로 나누고 앞뒤 공백·빈 값·중복을 뺀다 */
    public static List<String> splitAliases(String aliases) {
        if (aliases == null) return List.of();
        return java.util.Arrays.stream(aliases.split(","))
            .map(String::strip).filter(s -> !s.isEmpty()).distinct().toList();
    }

    private static Map<String, Object> snapshot(EvidenceType t) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", t.getCode());
        m.put("name", t.getName());
        m.put("defaultTarget", t.getDefaultTarget());
        m.put("sortOrder", t.getSortOrder());
        m.put("active", t.isActive());
        m.put("aliases", t.getAliases());
        return m;
    }

    private static EvidenceDtos.Type toResponse(EvidenceType t) {
        return new EvidenceDtos.Type(t.getEvidenceTypeId(), t.getCode(), t.getName(), t.getDefaultTarget(),
            t.getSortOrder(), t.isActive(), splitAliases(t.getAliases()));
    }
}
