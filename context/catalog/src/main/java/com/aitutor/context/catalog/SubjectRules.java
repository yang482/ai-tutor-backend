package com.aitutor.context.catalog;

import java.util.regex.Pattern;

import static com.aitutor.context.catalog.SubjectCatalogException.Kind.DUPLICATE_SUBJECT;
import static com.aitutor.context.catalog.SubjectCatalogException.Kind.INVALID_SUBJECT;
import static com.aitutor.context.catalog.SubjectCatalogException.Kind.SUBJECT_NOT_FOUND;

/** 과목 코드 형식, 과목명 길이 규칙. */
public final class SubjectRules {
    private static final Pattern SUBJECT_CODE = Pattern.compile("[a-z][a-z0-9_]{0,31}");
    private static final int MAX_NAME_LENGTH = 80;

    private SubjectRules() {
    }

    public static void requireValidCode(String subjectCode) {
        if (subjectCode == null || !SUBJECT_CODE.matcher(subjectCode).matches()) {
            throw new SubjectCatalogException(INVALID_SUBJECT,
                "과목 코드는 소문자로 시작하는 1~32자의 영문 소문자, 숫자, 밑줄이어야 합니다.");
        }
    }

    /** 연속 공백을 하나로 줄이고 앞뒤 공백을 지운 과목명을 돌려준다. */
    public static String normalizeName(String name) {
        String normalized = name.replaceAll("(?U)\\s+", " ").strip();
        if (normalized.isEmpty() || normalized.codePointCount(0, normalized.length()) > MAX_NAME_LENGTH) {
            throw new SubjectCatalogException(INVALID_SUBJECT, "과목명은 1~80자여야 합니다.");
        }
        return normalized;
    }

    public static SubjectCatalogException duplicateCode() {
        return new SubjectCatalogException(DUPLICATE_SUBJECT, "이미 존재하는 과목 코드입니다.");
    }

    public static SubjectCatalogException notFound() {
        return new SubjectCatalogException(SUBJECT_NOT_FOUND, "과목을 찾을 수 없습니다.");
    }
}
