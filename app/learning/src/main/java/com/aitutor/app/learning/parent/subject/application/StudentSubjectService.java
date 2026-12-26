package com.aitutor.app.learning.parent.subject.application;

import com.aitutor.context.account.AccountService;
import com.aitutor.context.account.SchoolLevel;
import com.aitutor.context.catalog.StudentSubjectRepository;
import com.aitutor.context.catalog.SubjectAvailability;
import com.aitutor.context.catalog.SubjectCatalogException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.aitutor.context.catalog.SubjectCatalogException.Kind.SUBJECT_NOT_ASSIGNABLE;

/** 부모가 자신의 학생에게 학습 과목을 지정한다. */
@Service
public class StudentSubjectService {
    private final AccountService accounts;
    private final StudentSubjectRepository repository;

    StudentSubjectService(AccountService accounts, StudentSubjectRepository repository) {
        this.accounts = accounts;
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public StudentSubjects subjects(UUID parentId, UUID studentId) {
        var student = accounts.student(parentId, studentId);
        return view(repository.findSubjectAvailabilities(studentId, student.schoolLevel()));
    }

    /**
     * 지정 목록을 한 번에 교체한다. 같은 학생의 요청은 학생 행 잠금으로 차례대로 처리하고, 지정할 수 없는 과목이
     * 하나라도 있으면 아무것도 바꾸지 않는다.
     */
    @Transactional
    public StudentSubjects replace(UUID parentId, UUID studentId, Collection<String> subjectCodes) {
        var student = accounts.lockStudent(parentId, studentId);
        var subjects = availabilities(studentId, student.schoolLevel()).stream()
            .collect(Collectors.toMap(availability -> availability.subject().subjectCode(), Function.identity()));
        for (String subjectCode : subjectCodes) {
            var availability = subjects.get(subjectCode);
            if (availability == null || !availability.allowedInReplacement()) {
                throw new SubjectCatalogException(SUBJECT_NOT_ASSIGNABLE, "지정할 수 없는 과목이 포함되어 있습니다.");
            }
        }
        repository.replaceAssignedSubjects(studentId, subjectCodes);
        return view(availabilities(studentId, student.schoolLevel()));
    }

    private List<SubjectAvailability> availabilities(UUID studentId, SchoolLevel schoolLevel) {
        return repository.findSubjectAvailabilities(studentId, schoolLevel);
    }

    private static StudentSubjects view(List<SubjectAvailability> subjects) {
        return new StudentSubjects(
            subjects.stream().filter(SubjectAvailability::assignable).map(SubjectAvailability::subject).toList(),
            subjects.stream().filter(SubjectAvailability::assigned)
                .map(availability -> availability.subject().subjectCode()).toList());
    }
}
