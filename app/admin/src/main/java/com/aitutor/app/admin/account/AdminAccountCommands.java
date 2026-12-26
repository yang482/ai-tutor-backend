package com.aitutor.app.admin.account;

import com.aitutor.AdminApplication;
import com.aitutor.context.account.AccountException;
import com.aitutor.context.account.AccountService;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import java.util.Arrays;
import java.util.function.Supplier;

/** 터미널에서 실행하는 관리자 계정 생성과 비밀번호 재설정. 비밀번호는 인수로 받지 않는다. */
public final class AdminAccountCommands {
    private static final String CREATE = "create-admin";
    private static final String RESET = "reset-password";

    private AdminAccountCommands() { }

    /** 계정 명령이면 실행하고 {@code true}를 돌려준다. 실패하면 종료 코드 1로 끝낸다. */
    public static boolean runIfRequested(String[] args) {
        if (args.length == 0 || (!CREATE.equals(args[0]) && !RESET.equals(args[0]))) {
            return false;
        }
        var console = System.console();
        if (console == null) {
            System.err.println("비밀번호를 입력할 수 있는 터미널에서 실행해 주세요.");
            System.exit(1);
        }
        try {
            console.printf("%s%n", run(args, prompt -> console.readPassword("%s", prompt),
                () -> new SpringApplicationBuilder(AdminApplication.class).web(WebApplicationType.NONE).run()));
        } catch (CommandException e) {
            console.printf("%s%n", e.getMessage());
            System.exit(1);
        }
        return true;
    }

    /** 설정 오류를 먼저 알 수 있게 애플리케이션을 띄운 뒤 비밀번호를 묻는다. */
    static String run(String[] args, PasswordPrompt prompt, Supplier<ConfigurableApplicationContext> application) {
        boolean create = CREATE.equals(args[0]);
        if (args.length != (create ? 3 : 2)) {
            throw new CommandException("사용법: " + (create ? CREATE + " <로그인 ID> <별명>" : RESET + " <로그인 ID>"));
        }
        try (var context = start(application)) {
            var accounts = context.getBean(AccountService.class);
            String password = readPassword(prompt);
            if (create) {
                accounts.createAdmin(args[1], args[2], password);
                return "관리자 계정을 만들었습니다.";
            }
            if (!accounts.resetPassword(args[1], password)) {
                throw new CommandException("관리자나 부모 계정에서 이 로그인 ID를 찾을 수 없습니다.");
            }
            return "비밀번호를 재설정했습니다. 이 계정은 모든 기기에서 로그아웃됩니다.";
        } catch (AccountException e) {
            throw new CommandException(e.reason() == AccountException.Reason.DUPLICATE_ACCOUNT
                ? "이미 사용 중인 로그인 ID입니다." : e.getMessage());
        }
    }

    private static ConfigurableApplicationContext start(Supplier<ConfigurableApplicationContext> application) {
        try {
            return application.get();
        } catch (RuntimeException e) {
            // 원인은 Spring Boot가 이미 출력했다.
            throw new CommandException("설정이나 DB 연결 문제로 실행하지 못했습니다. 위에 나온 오류를 확인해 주세요.");
        }
    }

    private static String readPassword(PasswordPrompt prompt) {
        char[] password = prompt.read("새 비밀번호 (8~128자, 화면에 표시되지 않음): ");
        char[] confirmation = password == null ? null : prompt.read("새 비밀번호 확인: ");
        try {
            if (password == null || confirmation == null) {
                throw new CommandException("비밀번호를 입력하지 않아 중단했습니다.");
            }
            if (!Arrays.equals(password, confirmation)) {
                throw new CommandException("비밀번호가 서로 다릅니다. 다시 실행해 주세요.");
            }
            return new String(password);
        } finally {
            clear(password);
            clear(confirmation);
        }
    }

    private static void clear(char[] password) {
        if (password != null) {
            Arrays.fill(password, '\0');
        }
    }

    @FunctionalInterface
    interface PasswordPrompt {
        /** 입력이 끝났으면 {@code null}을 돌려준다. */
        char[] read(String prompt);
    }

    static final class CommandException extends RuntimeException {
        CommandException(String message) {
            super(message);
        }
    }
}
