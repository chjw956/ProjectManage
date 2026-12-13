package com.example.projtrack.auth.login;

import java.util.Map;

/** 개발·테스트용 가짜 디렉터리 (auth.mode=fake). prod 프로필에서는 쓸 수 없다 ({@link LoginConfig}) */
public class FakeDirectoryAuthenticator implements DirectoryAuthenticator {

    private final Map<String, String> users;

    public FakeDirectoryAuthenticator(Map<String, String> users) {
        this.users = users == null ? Map.of() : Map.copyOf(users);
    }

    @Override
    public Result authenticate(String username, String password) {
        String expected = users.get(username);
        if (expected == null || !expected.equals(password)) return Result.fail(Outcome.BAD_CREDENTIALS);
        return new Result(Outcome.OK, username, null);
    }
}
