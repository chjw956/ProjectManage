package com.example.projtrack.auth.ehr;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StatusCodeMapperTest {

    private final StatusCodeMapper mapper = new StatusCodeMapper(Map.of(
        "N", EmploymentStatus.ACTIVE,
        "Y", EmploymentStatus.RETIRED,
        "L1", EmploymentStatus.LEAVE));

    @Test
    void mapsConfiguredCodes() {
        assertThat(mapper.map("N")).contains(EmploymentStatus.ACTIVE);
        assertThat(mapper.map("Y")).contains(EmploymentStatus.RETIRED);
        assertThat(mapper.map("L1")).contains(EmploymentStatus.LEAVE);
    }

    @Test
    void ignoresSurroundingSpacesAndCase() {
        assertThat(mapper.map(" n ")).contains(EmploymentStatus.ACTIVE);
        assertThat(mapper.map("l1")).contains(EmploymentStatus.LEAVE);
    }

    @Test
    void unknownOrEmptyCodeIsEmpty() {
        assertThat(mapper.map("X")).isEmpty();
        assertThat(mapper.map("")).isEmpty();
        assertThat(mapper.map("   ")).isEmpty();
        assertThat(mapper.map(null)).isEmpty();
    }

    @Test
    void emptyMappingIsReported() {
        assertThat(new StatusCodeMapper(Map.of()).isEmpty()).isTrue();
        assertThat(mapper.isEmpty()).isFalse();
    }

    @Test
    void rejectsCodesThatCollideAfterNormalizing() {
        Map<String, EmploymentStatus> m = new LinkedHashMap<>();
        m.put("y", EmploymentStatus.RETIRED);
        m.put("Y ", EmploymentStatus.ACTIVE);
        assertThatThrownBy(() -> new StatusCodeMapper(m))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("겹칩니다");
    }

    @Test
    void rejectsBlankCode() {
        assertThatThrownBy(() -> new StatusCodeMapper(Map.of(" ", EmploymentStatus.ACTIVE)))
            .isInstanceOf(IllegalArgumentException.class);
    }
}
