package com.example.projtrack.auth.login;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ldap.core.DirContextAdapter;
import org.springframework.ldap.core.DirContextOperations;
import org.springframework.security.authentication.AccountExpiredException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.CredentialsExpiredException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.ldap.authentication.ad.ActiveDirectoryLdapAuthenticationProvider;
import org.springframework.security.ldap.userdetails.UserDetailsContextMapper;

import java.util.Arrays;
import java.util.Collection;
import java.util.List;

/**
 * 사내 AD 로그인 (결정 PD-1·PD-3). LDAPS 바인드로 비밀번호를 확인하고 sAMAccountName·employeeID를 읽는다.
 * 평문 LDAP(ldap://)은 설정해도 시작하지 않는다.
 */
@Slf4j
public class AdDirectoryAuthenticator implements DirectoryAuthenticator {

    private final ActiveDirectoryLdapAuthenticationProvider provider;

    public AdDirectoryAuthenticator(AuthProperties.Ldap ldap) {
        if (ldap == null || ldap.domain() == null || ldap.domain().isBlank() || ldap.url() == null || ldap.url().isBlank()) {
            throw new IllegalStateException("auth.mode=ldap: auth.ldap.domain·url이 필요합니다");
        }
        List<String> urls = Arrays.stream(ldap.url().trim().split("\\s+")).toList();
        if (!urls.stream().allMatch(u -> u.toLowerCase().startsWith("ldaps://"))) {
            throw new IllegalStateException("auth.ldap.url은 ldaps:// 만 허용합니다 (결정 PD-3): " + urls);
        }
        String rootDn = ldap.rootDn() == null || ldap.rootDn().isBlank() ? null : ldap.rootDn().strip();
        provider = new ActiveDirectoryLdapAuthenticationProvider(ldap.domain().strip(), String.join(" ", urls), rootDn);
        provider.setConvertSubErrorCodesToExceptions(true);
        provider.setUserDetailsContextMapper(new AccountMapper());
        log.info("AD 로그인: domain={}, servers={}", ldap.domain(), urls.size());
    }

    @Override
    public Result authenticate(String username, String password) {
        try {
            var auth = provider.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(username, password));
            AdAccount a = (AdAccount) auth.getPrincipal();
            return new Result(Outcome.OK, a.getUsername(), a.employeeId);
        } catch (LockedException e) {
            return Result.fail(Outcome.ACCOUNT_LOCKED);
        } catch (DisabledException | AccountExpiredException e) {
            return Result.fail(Outcome.ACCOUNT_DISABLED);
        } catch (CredentialsExpiredException e) {
            return Result.fail(Outcome.PASSWORD_EXPIRED);
        } catch (BadCredentialsException e) {
            return Result.fail(Outcome.BAD_CREDENTIALS);
        } catch (AuthenticationException e) {
            // 연결 실패·검색 실패 등 (비밀번호와 무관)
            throw new DirectoryUnavailableException("AD 인증 서버 오류: " + e.getClass().getSimpleName(), e);
        }
    }

    static final class AdAccount extends User {
        final String employeeId;
        AdAccount(String account, String employeeId) {
            super(account, "", List.of());
            this.employeeId = employeeId;
        }
    }

    static final class AccountMapper implements UserDetailsContextMapper {
        @Override
        public UserDetails mapUserFromContext(DirContextOperations ctx, String username,
                                              Collection<? extends GrantedAuthority> authorities) {
            String account = ctx.getStringAttribute("sAMAccountName");
            return new AdAccount(account == null ? username : account, ctx.getStringAttribute("employeeID"));
        }

        @Override
        public void mapUserToContext(UserDetails user, DirContextAdapter ctx) {
            throw new UnsupportedOperationException();
        }
    }
}
