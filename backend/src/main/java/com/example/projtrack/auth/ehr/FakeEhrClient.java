package com.example.projtrack.auth.ehr;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

/**
 * 메모리 기반 가짜 e-HR (local·테스트용, {@code ehr.client=fake}). 데이터는 전부 가상이다.
 * 테스트에서 사원 추가·변경·장애를 흉내 낸다.
 */
@Component
@ConditionalOnProperty(name = "ehr.client", havingValue = "fake")
public class FakeEhrClient implements EhrClient {

    private final Map<String, EhrEmployee> employees = new LinkedHashMap<>();
    private final Map<String, EhrDept> depts = new LinkedHashMap<>();
    /** 사번 키 없이 그대로 덧붙이는 행 (사번 중복·빈 값 흉내) */
    private final List<EhrEmployee> rawRows = new ArrayList<>();
    private RuntimeException failure;

    @Override
    public synchronized List<EhrEmployee> fetchAllEmployees() {
        if (failure != null) throw failure;
        List<EhrEmployee> all = new ArrayList<>(employees.values());
        all.addAll(rawRows);
        return all;
    }

    @Override
    public synchronized List<EhrDept> fetchAllDepts() {
        if (failure != null) throw failure;
        return new ArrayList<>(depts.values());
    }

    public synchronized void put(EhrEmployee e) {
        employees.put(e.empNo(), e);
    }

    /** 검증 테스트용: 사번으로 덮어쓰지 않고 그대로 덧붙인다 */
    public synchronized void putRaw(EhrEmployee e) {
        rawRows.add(e);
    }

    public synchronized void putDept(EhrDept d) {
        depts.put(d.deptCode(), d);
    }

    public synchronized void update(String empNo, UnaryOperator<EhrEmployee> change) {
        employees.computeIfPresent(empNo, (k, v) -> change.apply(v));
    }

    public synchronized void remove(String empNo) {
        employees.remove(empNo);
    }

    /** 다음 조회부터 예외를 던진다 (null이면 정상). e-HR 장애 흉내. */
    public synchronized void failWith(RuntimeException e) {
        this.failure = e;
    }

    public synchronized void reset() {
        employees.clear();
        depts.clear();
        rawRows.clear();
        failure = null;
    }
}
