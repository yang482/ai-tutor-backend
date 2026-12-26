package com.aitutor.shared.web.auth.response;

import com.aitutor.context.account.AccountProfileResult;
import com.aitutor.context.account.AccountRole;
import com.aitutor.context.account.SchoolLevel;

import java.util.UUID;

public record ProfileResponse(UUID accountId, String loginId, String nickname, AccountRole role,
                              SchoolLevel schoolLevel, Integer grade) {
    public static ProfileResponse from(AccountProfileResult accountProfileResult) {
        return new ProfileResponse(accountProfileResult.accountId(), accountProfileResult.loginId(),
            accountProfileResult.nickname(), accountProfileResult.role(), accountProfileResult.schoolLevel(),
            accountProfileResult.grade());
    }
}
