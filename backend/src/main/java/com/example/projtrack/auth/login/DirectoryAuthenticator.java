package com.example.projtrack.auth.login;

/**
 * 디렉터리(AD) 비밀번호 확인 (pilot-auth-deploy.md A-1). 비밀번호를 저장하지 않고 확인만 한다.
 * 디렉터리에 연결할 수 없으면 {@link DirectoryUnavailableException}.
 */
public interface DirectoryAuthenticator {

    Result authenticate(String username, String password);

    enum Outcome { OK, BAD_CREDENTIALS, ACCOUNT_LOCKED, ACCOUNT_DISABLED, PASSWORD_EXPIRED }

    /** @param account 디렉터리의 계정 이름(sAMAccountName), @param employeeId 사번(AD employeeID, 없으면 null) */
    record Result(Outcome outcome, String account, String employeeId) {
        public static Result fail(Outcome o) { return new Result(o, null, null); }
        public boolean ok() { return outcome == Outcome.OK; }
    }

    class DirectoryUnavailableException extends RuntimeException {
        public DirectoryUnavailableException(String message, Throwable cause) { super(message, cause); }
    }
}
