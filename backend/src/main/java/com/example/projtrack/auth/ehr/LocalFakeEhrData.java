package com.example.projtrack.auth.ehr;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import static com.example.projtrack.auth.ehr.EmploymentStatus.ACTIVE;
import static com.example.projtrack.auth.ehr.EmploymentStatus.RETIRED;

/**
 * local 프로필: FakeEhrClient를 시드(R__seed_local.sql)와 같은 가상 인원으로 채운다.
 * 시드와 값이 같으므로 local에서 동기화를 돌려도 변경이 생기지 않는다.
 */
@Component
@Profile("local")
public class LocalFakeEhrData implements ApplicationRunner {

    private final ObjectProvider<FakeEhrClient> fake;

    public LocalFakeEhrData(ObjectProvider<FakeEhrClient> fake) {
        this.fake = fake;
    }

    @Override
    public void run(ApplicationArguments args) {
        fake.ifAvailable(c -> {
            c.putDept(new EhrDept("D100", "디지털혁신팀", null, true));
            c.putDept(new EhrDept("D200", "연구지원팀", null, true));
            c.putDept(new EhrDept("D300", "개발팀", null, true));
            c.putDept(new EhrDept("D400", "품질팀", null, true));
            c.putDept(new EhrDept("D900", "IT운영팀", null, true));
            c.put(emp("E0001", "kminj", "김민준", "D100", "디지털혁신팀", "책임", null, false, ACTIVE));
            c.put(emp("E0002", "lseoy", "이서연", "D200", "연구지원팀", "책임", null, false, ACTIVE));
            c.put(emp("E0003", "parkth", "박태현", "D300", "개발팀", "선임", null, false, ACTIVE));
            c.put(emp("E0004", "choisj", "최수진", "D100", "디지털혁신팀", "수석", "TEAM_LEAD", true, ACTIVE));
            c.put(emp("E0005", "jungha", "정하늘", "D400", "품질팀", "선임", null, false, ACTIVE));
            c.put(emp("E0006", "hanyr", "한예린", "D300", "개발팀", "선임", null, false, RETIRED));
            c.put(emp("E0007", "yoonsj", "윤서준", "D200", "연구지원팀", "책임", null, false, ACTIVE));
            c.put(emp("E0008", "kangdy", "강도윤", "D900", "IT운영팀", "선임", null, false, ACTIVE));
        });
    }

    private static EhrEmployee emp(String empNo, String login, String name, String dept, String deptName,
                                   String rank, String position, boolean head, EmploymentStatus status) {
        return new EhrEmployee(empNo, login, name, login + "@example.internal", dept, deptName,
            rank, position, head, status);
    }
}
