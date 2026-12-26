package com.aitutor.context.learning.session;

import java.time.Instant;
import java.util.UUID;

/**
 * {@code subjectPermitted}는 부모 지정과 학교급 조건을 충족하는지 나타낸다. 과목을 숨겨도 바뀌지 않는다.
 * {@code lastActivityAt}은 마지막 학습 활동 시각이다. 부모 메시지와 제목 변경은 활동이 아니다.
 * {@code subjectName}은 과목 목록과 관계없이 세션의 과목을 알리는 현재 과목 이름이다. 지정 해제·숨김·학교급 변경으로 목록에서 빠진 과목에도 채운다.
 * {@code unreadParentMessages}는 학생이 아직 읽지 않은 부모 메시지 수이다.
 */
public record LearningSession(UUID sessionId, State state, int hintCount, String subjectCode, String title,
                              boolean subjectEnabled, boolean subjectPermitted, String subjectName,
                              Instant lastActivityAt, int unreadParentMessages) {
    public static final String DEFAULT_TITLE = "새 학습 세션";
    public static final int MAX_TITLE_CODE_POINTS = 100;

    public LearningSession withLastActivityAt(Instant lastActivityAt) {
        return new LearningSession(sessionId, state, hintCount, subjectCode, title, subjectEnabled,
            subjectPermitted, subjectName, lastActivityAt, unreadParentMessages);
    }

    public enum State { AWAITING_QUESTION, REVIEWING_PROBLEM, SOLVING, COMPLETED }
}
