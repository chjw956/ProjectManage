package com.example.projtrack.auth.ehr;

/** 재직상태. e-HR 코드값 → 이 값 변환은 각 EhrClient 구현체 안에서만 한다 (§9 Q8). */
public enum EmploymentStatus {
    ACTIVE, LEAVE, RETIRED;

    public String label() {
        return switch (this) {
            case ACTIVE -> "재직";
            case LEAVE -> "휴직";
            case RETIRED -> "퇴사";
        };
    }
}
