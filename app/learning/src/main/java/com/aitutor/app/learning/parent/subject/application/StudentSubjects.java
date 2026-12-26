package com.aitutor.app.learning.parent.subject.application;

import com.aitutor.context.catalog.LearningSubject;

import java.util.List;

/**
 * 학생의 과목 지정 화면에 필요한 값.
 *
 * @param eligibleSubjects     지금 새로 지정할 수 있는 과목
 * @param assignedSubjectCodes 저장된 지정 전체. 숨김·학교급 변경으로 지금은 적용되지 않는 지정도 포함한다.
 */
public record StudentSubjects(List<LearningSubject> eligibleSubjects, List<String> assignedSubjectCodes) { }
