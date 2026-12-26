package com.aitutor.context.catalog.internal.persistence;

import com.aitutor.context.account.SchoolLevel;
import com.aitutor.context.catalog.LearningSubject;
import com.aitutor.context.catalog.StudentSubjectRepository;
import com.aitutor.context.catalog.SubjectAvailability;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Tuple;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

@Repository
public class StudentSubjectJpaRepository implements StudentSubjectRepository {
    @PersistenceContext
    private EntityManager entities;

    @Override
    public List<SubjectAvailability> findSubjectAvailabilities(UUID studentId, SchoolLevel schoolLevel) {
        List<?> rows = entities.createNativeQuery("""
            select subject.code, subject.name, subject.visible, subject.enabled,
                exists(select 1 from student_learning_subject assignment
                    where assignment.student_id = ?1 and assignment.subject_code = subject.code) assigned,
                exists(select 1 from learning_subject_school_level school_level_subject
                    where school_level_subject.school_level = ?2
                        and school_level_subject.subject_code = subject.code) school_level_applies
            from learning_subject subject
            order by subject.display_order, subject.code
            """, Tuple.class)
            .setParameter(1, studentId)
            .setParameter(2, schoolLevel.name())
            .getResultList();
        return rows.stream()
            .map(Tuple.class::cast)
            .map(row -> new SubjectAvailability(
                new LearningSubject(row.get(0, String.class), row.get(1, String.class), row.get(2, Boolean.class),
                    row.get(3, Boolean.class)),
                row.get(4, Boolean.class), row.get(5, Boolean.class)))
            .toList();
    }

    @Override
    public void replaceAssignedSubjects(UUID studentId, Collection<String> subjectCodes) {
        var missing = new HashSet<>(subjectCodes);
        entities.createQuery("""
            select assignment from StudentLearningSubjectEntity assignment where assignment.studentId = :studentId
            """, StudentLearningSubjectEntity.class)
            .setParameter("studentId", studentId)
            .getResultList()
            .forEach(assignment -> {
                if (!missing.remove(assignment.subjectCode())) {
                    entities.remove(assignment);
                }
            });
        missing.forEach(subjectCode -> entities.persist(new StudentLearningSubjectEntity(studentId, subjectCode)));
        entities.flush();
    }
}
