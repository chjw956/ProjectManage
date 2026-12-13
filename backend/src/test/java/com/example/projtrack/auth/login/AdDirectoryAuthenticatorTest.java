package com.example.projtrack.auth.login;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** AD 설정 검사 (결정 PD-3). 실제 AD 연결은 개발 서버에서 수동 확인 (docs/ops/deploy.md) */
class AdDirectoryAuthenticatorTest {

    @Test
    @DisplayName("ldaps:// 만 허용한다. 평문 ldap:// 이 하나라도 있으면 시작하지 않는다")
    void ldapsOnly() {
        assertThatThrownBy(() -> new AdDirectoryAuthenticator(
            new AuthProperties.Ldap("corp.example.internal", "ldap://ad1.corp.example.internal:389", null, null)))
            .isInstanceOf(IllegalStateException.class).hasMessageContaining("ldaps://");
        assertThatThrownBy(() -> new AdDirectoryAuthenticator(new AuthProperties.Ldap("corp.example.internal",
            "ldaps://ad1.corp.example.internal:636 ldap://ad2.corp.example.internal", null, null)))
            .isInstanceOf(IllegalStateException.class);
        assertThatCode(() -> new AdDirectoryAuthenticator(new AuthProperties.Ldap("corp.example.internal",
            "ldaps://ad1.corp.example.internal:636 ldaps://ad2.corp.example.internal:636", null, "username")))
            .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("도메인·주소가 없으면 시작하지 않는다")
    void required() {
        assertThatThrownBy(() -> new AdDirectoryAuthenticator(new AuthProperties.Ldap(null, "ldaps://ad1:636", null, null)))
            .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new AdDirectoryAuthenticator(null)).isInstanceOf(IllegalStateException.class);
    }
}
