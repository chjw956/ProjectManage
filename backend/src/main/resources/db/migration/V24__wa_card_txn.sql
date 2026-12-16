-- =============================================================================
-- V24: WA 법인카드 연동 — 수집 (docs/plans/slice-wa.md §D, WA-a, 결정 C-2·C-3·C-4)
--
-- wa_card        : 사업에 등록한 법인카드. 카드번호는 뒤 4자리만 둔다 (전체 번호 저장 금지, A-3)
-- wa_transaction : WA에서 가져온 카드 사용 거래. WA 거래 키로 한 번만 저장하고,
--                  그 카드(뒤 4자리 + 소지자)를 등록한 모든 사업에서 보인다 (C-2)
-- 사업·비목 매칭·적요·집행 항목 연결은 WA-b, 증적 기안은 WA-c에서 컬럼을 더한다.
-- timeline_event.type에는 CHECK가 없어 WA_CARD_CHANGED에 스키마 변경이 필요 없다.
-- =============================================================================

CREATE TABLE wa_card (
    wa_card_id      BIGSERIAL     PRIMARY KEY,
    project_id      BIGINT        NOT NULL REFERENCES project(project_id),
    last4           CHAR(4)       NOT NULL CHECK (last4 ~ '^[0-9]{4}$'),
    -- 카드 소지자 (재직 사용자). 공용 카드면 비우고 holder_name에 이름을 둔다
    holder_user_id  BIGINT        REFERENCES app_user(user_id),
    holder_name     VARCHAR(100)  NOT NULL,
    alias           VARCHAR(100),
    active          BOOLEAN       NOT NULL DEFAULT TRUE,
    created_by      VARCHAR(100)  NOT NULL,
    created_at      TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_by      VARCHAR(100)  NOT NULL,
    updated_at      TIMESTAMPTZ   NOT NULL DEFAULT now()
);

-- 사업 안에서 활성 카드는 (뒤 4자리, 소지자)가 겹치지 않는다. 공용 카드(소지자 없음)는 뒤 4자리당 1장 (C-3)
CREATE UNIQUE INDEX uq_wa_card_active_holder ON wa_card(project_id, last4, holder_user_id)
    WHERE active AND holder_user_id IS NOT NULL;
CREATE UNIQUE INDEX uq_wa_card_active_shared ON wa_card(project_id, last4)
    WHERE active AND holder_user_id IS NULL;
CREATE INDEX idx_wa_card_last4 ON wa_card(last4) WHERE active;

CREATE TABLE wa_transaction (
    wa_txn_id       BIGSERIAL     PRIMARY KEY,
    -- WA 거래 고유 ID. 없으면 (뒤 4자리·사용 일시·금액·가맹점) 해시 (C-4)
    wa_key          VARCHAR(200)  NOT NULL,
    last4           CHAR(4)       NOT NULL,
    holder_emp_no   VARCHAR(50),
    holder_name     VARCHAR(100),
    used_at         TIMESTAMPTZ   NOT NULL,
    merchant        VARCHAR(200)  NOT NULL,
    -- 원 단위. 취소는 음수가 올 수 있다 (A-4)
    amount          NUMERIC(15, 0) NOT NULL,
    -- PENDING 결재 전 / APPROVED 결재완료 / REJECTED 반려 / CANCELED 취소 (wa.mapping.status, A-4)
    wa_status       VARCHAR(20)   NOT NULL CHECK (wa_status IN ('PENDING', 'APPROVED', 'REJECTED', 'CANCELED')),
    -- WA 원 결재 문서 번호 (카드 사용 결재)
    wa_doc_no       VARCHAR(100),
    synced_at       TIMESTAMPTZ   NOT NULL,
    created_by      VARCHAR(100)  NOT NULL,
    created_at      TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_by      VARCHAR(100)  NOT NULL,
    updated_at      TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT uq_wa_transaction_key UNIQUE (wa_key)
);

CREATE INDEX idx_wa_transaction_last4 ON wa_transaction(last4, used_at);
