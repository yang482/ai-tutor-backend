package com.aitutor.context.account;


import java.security.Principal;
import java.util.UUID;

public record AccountProfileResult(UUID accountId, String loginId, String nickname, AccountRole role,
                                   SchoolLevel schoolLevel, Integer grade) implements Principal {
    @Override
    public String getName() {
        return accountId.toString();
    }
}
