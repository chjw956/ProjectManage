package com.example.projtrack.auth.ehr;

import java.util.List;

/**
 * e-HR 조회 인터페이스. 연동 방식(API / DB 뷰 / 파일)이 정해지면 구현체를 하나 추가한다.
 *
 * <p><b>동기화 배치(EhrSyncService)에서만 쓴다.</b> 권한 검사·조회 API는 이 인터페이스에 의존하지 않고
 * 동기화된 로컬 테이블만 읽는다. 그래서 e-HR이 장애 나도 플랫폼은 마지막 동기화 값으로 동작한다.</p>
 *
 * <p>구현체는 사내망 주소만 호출한다. 외부 API·클라우드를 호출하지 않는다.</p>
 */
public interface EhrClient {

    /** 전체 사원 스냅샷 (재직·휴직·퇴사 포함). */
    List<EhrEmployee> fetchAllEmployees();

    /** 전체 부서. */
    List<EhrDept> fetchAllDepts();
}
