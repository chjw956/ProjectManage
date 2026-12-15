package com.example.projtrack.auth.ehr;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

/**
 * e-HR의 한 사람 = 같은 이메일의 행들 (V21, 결정 E-14).
 * 본사(A 사번)·자회사(PA 사번) 겸직이면 행이 2개다. 이메일이 없는 행은 사번 하나가 한 사람이다.
 *
 * @param key  묶음 키: 이메일(소문자)이 있으면 {@code mail:이메일}, 없으면 {@code emp:사번}
 * @param rows 소속 행. 대표 소속이 맨 앞 (재직 → 본사 → 사번 순)
 */
public record EhrPerson(String key, List<EhrEmployee> rows, List<String> companies) {

    public EhrPerson {
        rows = List.copyOf(rows);
        companies = List.copyOf(companies);
    }

    /**
     * @param company 사번 → HQ | SUB
     */
    static EhrPerson of(String key, List<EhrEmployee> rows, Function<String, String> company) {
        List<EhrEmployee> sorted = rows.stream()
            .sorted(Comparator
                .comparing((EhrEmployee e) -> e.status() != EmploymentStatus.ACTIVE)
                .thenComparing(e -> !"HQ".equals(company.apply(e.empNo())))
                .thenComparing(e -> e.empNo().strip()))
            .toList();
        return new EhrPerson(key, sorted, sorted.stream().map(e -> company.apply(e.empNo())).toList());
    }

    /** 행을 사람으로 묶는다. 처음 나온 순서를 지킨다 */
    static List<EhrPerson> group(List<EhrEmployee> rows, Function<String, String> company) {
        java.util.Map<String, List<EhrEmployee>> byKey = new java.util.LinkedHashMap<>();
        for (EhrEmployee e : rows) {
            byKey.computeIfAbsent(keyOf(e), k -> new java.util.ArrayList<>()).add(e);
        }
        return byKey.entrySet().stream().map(en -> of(en.getKey(), en.getValue(), company)).toList();
    }

    static String keyOf(EhrEmployee e) {
        return e.email() == null || e.email().isBlank()
            ? "emp:" + e.empNo().strip()
            : "mail:" + e.email().strip().toLowerCase(Locale.ROOT);
    }

    /** 대표 소속: app_user의 사번·부서·직급·팀장 값과 새 계정의 로그인 계정에 쓴다 */
    public EhrEmployee primary() {
        return rows.get(0);
    }

    /** 사람의 재직상태: 소속 하나라도 재직이면 재직, 아니면 휴직이 있으면 휴직, 모두 퇴직이면 퇴직 */
    public EmploymentStatus status() {
        if (rows.stream().anyMatch(e -> e.status() == EmploymentStatus.ACTIVE)) return EmploymentStatus.ACTIVE;
        if (rows.stream().anyMatch(e -> e.status() == EmploymentStatus.LEAVE)) return EmploymentStatus.LEAVE;
        return EmploymentStatus.RETIRED;
    }

    /** 로그인 계정: 대표 소속 값, 없으면 다른 소속의 값 */
    public String loginId() {
        return rows.stream().map(EhrEmployee::loginId).filter(l -> l != null && !l.isBlank())
            .map(String::strip).findFirst().orElse(null);
    }

    public String email() {
        String mail = primary().email();
        return mail == null || mail.isBlank() ? null : mail.strip();
    }

    public List<String> empNos() {
        return rows.stream().map(e -> e.empNo().strip()).toList();
    }

    public String company(int i) {
        return companies.get(i);
    }

    /** 로그인 계정을 지운 사람 (겹친 퇴직자, E-10) */
    EhrPerson withoutLoginId() {
        return new EhrPerson(key, rows.stream().map(EhrPerson::stripLogin).toList(), companies);
    }

    private static EhrEmployee stripLogin(EhrEmployee e) {
        return new EhrEmployee(e.empNo(), null, e.name(), e.email(), e.deptCode(), e.deptName(), e.rankName(),
            e.positionCode(), e.deptHead(), e.statusCode(), e.status());
    }
}
