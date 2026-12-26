package com.aitutor.context.catalog;

import com.aitutor.context.account.SchoolLevel;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** 부모가 학생에게 지정한 과목. */
public interface StudentSubjectRepository {
    /** 모든 과목의 상태를 표시 순서와 과목 코드 순으로 돌려준다. */
    List<SubjectAvailability> findSubjectAvailabilities(UUID studentId, SchoolLevel schoolLevel);

    /** 학생의 지정 목록을 주어진 과목으로 바꾼다. 남는 지정은 그대로 두고 빠진 지정만 지운다. */
    void replaceAssignedSubjects(UUID studentId, Collection<String> subjectCodes);
}
