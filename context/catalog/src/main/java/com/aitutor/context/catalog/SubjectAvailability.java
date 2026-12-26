package com.aitutor.context.catalog;

/**
 * 학생 한 명에게 과목 하나가 어떤 상태인지 판정한다. 부모 지정, 학교급 적용, 공개({@code visible}), 사용
 * ({@code enabled}) 조건을 이 한곳에 모은다.
 *
 * @param assigned           부모가 학생에게 지정해 저장한 과목인지
 * @param schoolLevelApplies 학생의 현재 학교급에 과목이 적용되는지
 */
public record SubjectAvailability(LearningSubject subject, boolean assigned, boolean schoolLevelApplies) {
    /** 부모가 새로 지정할 수 있다. 학교급에 적용되는 공개 과목이다. */
    public boolean assignable() {
        return subject.visible() && schoolLevelApplies;
    }

    /**
     * 부모의 교체 요청에 넣을 수 있다. 새로 지정할 수 있거나 이미 지정돼 있으면 된다. 숨김이나 학교급 변경으로
     * 지금은 새로 지정할 수 없는 과목도 기존 지정은 유지할 수 있다.
     */
    public boolean allowedInReplacement() {
        return assigned || assignable();
    }

    /** 학생의 과목 목록에 표시한다. 사용 중지 과목도 표시한다. */
    public boolean listed() {
        return assigned && assignable();
    }

    /** 과목 범위 조건(지정과 학교급)을 충족한다. */
    public boolean permitted() {
        return assigned && schoolLevelApplies;
    }

    public boolean enabled() {
        return subject.enabled();
    }
}
