package com.aitutor.context.catalog;

import com.aitutor.context.account.SchoolLevel;

import java.util.List;
import java.util.Optional;
import java.util.Set;

public interface SubjectCatalogRepository {
    List<SubjectCatalogData> findSubjects();

    SubjectCatalogData createSubject(String subjectCode, String name, boolean visible, boolean enabled, int displayOrder,
                                     Set<SchoolLevel> schoolLevels);

    Optional<SubjectCatalogData> updateSubject(String subjectCode, String name, Boolean visible, Boolean enabled,
                                               Integer displayOrder, Set<SchoolLevel> schoolLevels);
}
