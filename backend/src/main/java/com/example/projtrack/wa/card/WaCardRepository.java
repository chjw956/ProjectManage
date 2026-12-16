package com.example.projtrack.wa.card;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface WaCardRepository extends JpaRepository<WaCard, Long> {

    List<WaCard> findByProjectIdOrderByActiveDescLast4AscWaCardIdAsc(Long projectId);

    List<WaCard> findByProjectIdAndActiveTrue(Long projectId);

    List<WaCard> findByActiveTrue();

    List<WaCard> findByLast4InAndActiveTrue(Collection<String> last4s);

    Optional<WaCard> findByWaCardIdAndProjectId(Long cardId, Long projectId);
}
