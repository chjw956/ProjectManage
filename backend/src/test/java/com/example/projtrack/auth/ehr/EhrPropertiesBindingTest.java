package com.example.projtrack.auth.ehr;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 설정 바인딩: 생성자가 여럿인 record는 @ConstructorBinding이 없으면 값이 조용히 비므로 확인한다 */
class EhrPropertiesBindingTest {

    @Test
    @DisplayName("ehr.mapping.status·subsidiary-emp-no-prefixes가 바인딩된다")
    void bindsMapping() {
        var source = new MapConfigurationPropertySource(Map.of(
            "ehr.client", "db",
            "ehr.mapping.status.N", "ACTIVE",
            "ehr.mapping.status.Y", "RETIRED",
            "ehr.mapping.subsidiary-emp-no-prefixes[0]", "PA"));

        EhrProperties props = new Binder(source).bind("ehr", EhrProperties.class).get();

        assertThat(props.mapping().status()).containsEntry("N", EmploymentStatus.ACTIVE)
            .containsEntry("Y", EmploymentStatus.RETIRED);
        assertThat(props.mapping().company("PA2601001")).isEqualTo("SUB");
        assertThat(props.mapping().company("A1602001")).isEqualTo("HQ");
    }

    @Test
    @DisplayName("접두어를 적지 않으면 기본 PA")
    void defaultPrefix() {
        var source = new MapConfigurationPropertySource(Map.of("ehr.mapping.status.N", "ACTIVE"));

        EhrProperties props = new Binder(source).bind("ehr", EhrProperties.class).get();

        assertThat(props.mapping().subsidiaryEmpNoPrefixes()).containsExactly("PA");
    }
}
