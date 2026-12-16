package com.example.projtrack.wa.card;

import com.example.projtrack.common.AuditableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** 사업에 등록한 법인카드 (slice-wa.md §D-1). 카드번호는 뒤 4자리만. 지우지 않고 {@code active=false}로 해제한다. */
@Entity
@Table(name = "wa_card")
@Getter
@Setter
@NoArgsConstructor
public class WaCard extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "wa_card_id")
    private Long waCardId;

    @Column(name = "project_id", nullable = false)
    private Long projectId;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(nullable = false, length = 4)
    private String last4;

    @Column(name = "holder_user_id")
    private Long holderUserId;

    @Column(name = "holder_name", nullable = false, length = 100)
    private String holderName;

    @Column(length = 100)
    private String alias;

    @Column(nullable = false)
    private boolean active = true;

    /** 화면 표시: "1234 · 김가상 · 연구장비 구매용" */
    public String label() {
        return last4 + " · " + holderName + (alias == null || alias.isBlank() ? "" : " · " + alias);
    }
}
