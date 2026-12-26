package com.aitutor.context.catalog.internal.persistence;

import com.aitutor.context.account.SchoolLevel;
import com.aitutor.context.catalog.SubjectCatalogData;
import com.aitutor.context.catalog.SubjectCatalogRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.Set;

@Repository
public class SubjectCatalogJpaRepository implements SubjectCatalogRepository {
    @PersistenceContext
    private EntityManager entities;

    @Override
    @Transactional(readOnly = true)
    public List<SubjectCatalogData> findSubjects() {
        return entities.createQuery("""
            select subject from LearningSubjectEntity subject left join fetch subject.schoolLevels
            order by subject.displayOrder, subject.subjectCode
            """, LearningSubjectEntity.class)
            .getResultList()
            .stream()
            .map(LearningSubjectEntity::toSubjectCatalogData)
            .toList();
    }

    @Override
    @Transactional
    public SubjectCatalogData createSubject(String subjectCode, String name, boolean visible, boolean enabled,
                                            int displayOrder, Set<SchoolLevel> schoolLevels) {
        var subject = LearningSubjectEntity.create(subjectCode, name, visible, enabled, displayOrder, schoolLevels);
        entities.persist(subject);
        entities.flush();
        return subject.toSubjectCatalogData();
    }

    @Override
    @Transactional
    public Optional<SubjectCatalogData> updateSubject(String subjectCode, String name, Boolean visible, Boolean enabled,
                                                      Integer displayOrder, Set<SchoolLevel> schoolLevels) {
        var subject = entities.find(LearningSubjectEntity.class, subjectCode, LockModeType.PESSIMISTIC_WRITE);
        if (subject == null) {
            return Optional.empty();
        }
        subject.update(name, visible, enabled, displayOrder, schoolLevels);
        return Optional.of(subject.toSubjectCatalogData());
    }
}
