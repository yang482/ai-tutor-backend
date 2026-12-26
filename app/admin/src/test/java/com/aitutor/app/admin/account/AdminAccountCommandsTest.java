package com.aitutor.app.admin.account;

import com.aitutor.app.admin.account.AdminAccountCommands.CommandException;
import com.aitutor.context.account.AccountException;
import com.aitutor.context.account.AccountService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ConfigurableApplicationContext;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AdminAccountCommandsTest {
    private static final String[] CREATE = {"create-admin", "admin", "관리자"};

    private final AccountService accounts = mock();
    private final ConfigurableApplicationContext context = mock();

    @BeforeEach
    void provideAccounts() {
        when(context.getBean(AccountService.class)).thenReturn(accounts);
    }

    @Test
    void createsAnAdministratorAfterConfirmingThePassword() {
        assertThat(run(CREATE, "password-1", "password-1")).contains("만들었습니다");

        verify(accounts).createAdmin("admin", "관리자", "password-1");
        verify(context).close();
    }

    @Test
    void rejectsMismatchedOrMissingPasswords() {
        assertFails("서로 다릅니다", CREATE, "password-1", "password-2");
        assertFails("입력하지 않아", CREATE);
        assertFails("입력하지 않아", CREATE, "password-1");

        verifyNoInteractions(accounts);
    }

    @Test
    void explainsAccountErrorsInOneLine() {
        var duplicate = mock(AccountException.class);
        when(duplicate.reason()).thenReturn(AccountException.Reason.DUPLICATE_ACCOUNT);
        var invalid = mock(AccountException.class);
        when(invalid.reason()).thenReturn(AccountException.Reason.INVALID_INPUT);
        when(invalid.getMessage()).thenReturn("비밀번호는 8~128자로 입력해 주세요.");
        when(accounts.createAdmin(any(), any(), any())).thenThrow(duplicate, invalid);

        assertFails("이미 사용 중인 로그인 ID", CREATE, "password-1", "password-1");
        assertFails("8~128자", CREATE, "short", "short");
    }

    @Test
    void resetsThePasswordOfAnExistingAccountOnly() {
        when(accounts.resetPassword("admin", "password-1")).thenReturn(true);

        assertThat(run(new String[] {"reset-password", "admin"}, "password-1", "password-1")).contains("재설정했습니다");
        assertFails("찾을 수 없습니다", new String[] {"reset-password", "nobody"}, "password-1", "password-1");
    }

    @Test
    void showsUsageBeforeStartingAndStartupFailureBeforeAskingForAPassword() {
        assertFails("사용법: create-admin", new String[] {"create-admin", "admin"});
        verifyNoInteractions(context);

        assertThatExceptionOfType(CommandException.class).isThrownBy(() -> AdminAccountCommands.run(CREATE,
            prompt -> { throw new AssertionError("비밀번호를 묻기 전에 끝나야 한다."); },
            () -> { throw new IllegalStateException("startup"); })).withMessageContaining("설정이나 DB 연결 문제");
    }

    private void assertFails(String message, String[] args, String... passwords) {
        assertThatExceptionOfType(CommandException.class).isThrownBy(() -> run(args, passwords))
            .withMessageContaining(message);
    }

    private String run(String[] args, String... passwords) {
        List<char[]> typed = Arrays.stream(passwords).map(String::toCharArray).toList();
        var input = new ArrayDeque<>(typed);
        String result;
        try {
            result = AdminAccountCommands.run(args, prompt -> input.poll(), () -> context);
        } finally {
            assertThat(typed).allSatisfy(password -> assertThat(password).containsOnly('\0'));
        }
        return result;
    }
}
