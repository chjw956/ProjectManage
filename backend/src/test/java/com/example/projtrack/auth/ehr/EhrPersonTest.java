package com.example.projtrack.auth.ehr;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static com.example.projtrack.auth.ehr.EmploymentStatus.*;
import static org.assertj.core.api.Assertions.assertThat;

/** 이메일 = 한 사람 묶기 규칙 (V21, 결정 E-14). 가상 사번·이메일만 쓴다 */
class EhrPersonTest {

    private final EhrProperties.Mapping mapping = new EhrProperties.Mapping(Map.of());

    @Test
    @DisplayName("회사 구분: PA 사번은 자회사, 그 외는 본사 (접두어 설정 가능)")
    void company() {
        assertThat(mapping.company("A0000001")).isEqualTo("HQ");
        assertThat(mapping.company("PA000001")).isEqualTo("SUB");
        assertThat(mapping.company("E0001")).isEqualTo("HQ");
        assertThat(new EhrProperties.Mapping(Map.of(), List.of("SX")).company("SX01")).isEqualTo("SUB");
    }

    @Test
    @DisplayName("같은 이메일(대소문자·공백 무시)은 한 사람, 이메일 없는 행은 사번마다 한 사람")
    void groupsByEmail() {
        List<EhrPerson> persons = EhrPerson.group(List.of(
            row("A01", "gil", " Gil@Example.internal ", "D1", ACTIVE),
            row("PA01", "PA01", "gil@example.internal", "S1", ACTIVE),
            row("A02", "nomail1", null, "D1", ACTIVE),
            row("A03", "nomail2", "", "D1", ACTIVE)
        ), mapping::company);

        assertThat(persons).extracting(EhrPerson::key)
            .containsExactly("mail:gil@example.internal", "emp:A02", "emp:A03");
        assertThat(persons.get(0).empNos()).containsExactly("A01", "PA01");
        assertThat(persons.get(0).companies()).containsExactly("HQ", "SUB");
    }

    @Test
    @DisplayName("대표 소속: 재직 중인 소속 → 본사 → 사번 순")
    void primary() {
        EhrPerson both = person(row("PA01", "PA01", "m@x.internal", "S1", ACTIVE),
            row("A01", "gil", "m@x.internal", "D1", ACTIVE));
        assertThat(both.primary().empNo()).isEqualTo("A01");
        assertThat(both.loginId()).isEqualTo("gil");

        EhrPerson hqRetired = person(row("A01", "gil", "m@x.internal", "D1", RETIRED),
            row("PA01", "PA01", "m@x.internal", "S1", ACTIVE));
        assertThat(hqRetired.primary().empNo()).isEqualTo("PA01");
        assertThat(hqRetired.loginId()).isEqualTo("PA01");
    }

    @Test
    @DisplayName("재직상태: 하나라도 재직이면 재직, 아니면 휴직, 모두 퇴직이면 퇴직")
    void status() {
        assertThat(person(row("A01", "a", "m@x.internal", "D1", RETIRED),
            row("PA01", "p", "m@x.internal", "S1", ACTIVE)).status()).isEqualTo(ACTIVE);
        assertThat(person(row("A01", "a", "m@x.internal", "D1", RETIRED),
            row("PA01", "p", "m@x.internal", "S1", LEAVE)).status()).isEqualTo(LEAVE);
        assertThat(person(row("A01", "a", "m@x.internal", "D1", RETIRED),
            row("PA01", "p", "m@x.internal", "S1", RETIRED)).status()).isEqualTo(RETIRED);
    }

    @Test
    @DisplayName("대표 소속에 로그인 계정이 없으면 다른 소속의 값")
    void loginIdFallback() {
        EhrPerson p = person(row("A01", null, "m@x.internal", "D1", ACTIVE),
            row("PA01", "sub-login", "m@x.internal", "S1", ACTIVE));
        assertThat(p.primary().empNo()).isEqualTo("A01");
        assertThat(p.loginId()).isEqualTo("sub-login");
    }

    private EhrPerson person(EhrEmployee... rows) {
        List<EhrPerson> persons = EhrPerson.group(List.of(rows), mapping::company);
        assertThat(persons).hasSize(1);
        return persons.get(0);
    }

    private static EhrEmployee row(String empNo, String login, String email, String dept, EmploymentStatus s) {
        return new EhrEmployee(empNo, login, "가상" + empNo, email, dept, "부서-" + dept, "선임", null, false, s);
    }
}
