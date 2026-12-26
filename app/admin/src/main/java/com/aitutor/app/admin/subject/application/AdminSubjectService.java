package com.aitutor.app.admin.subject.application;

import com.aitutor.context.account.SchoolLevel;
import com.aitutor.context.catalog.SubjectCatalogData;
import com.aitutor.context.catalog.SubjectCatalogRepository;
import com.aitutor.context.catalog.SubjectRules;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;

@Service
public class AdminSubjectService {
    private final SubjectCatalogRepository catalog;

    AdminSubjectService(SubjectCatalogRepository catalog) {
        this.catalog = catalog;
    }

    public List<SubjectCatalogData> list() {
        return catalog.findSubjects();
    }

    public SubjectCatalogData create(String subjectCode, String name, boolean visible, boolean enabled,
                                     int displayOrder, Set<SchoolLevel> schoolLevels) {
        SubjectRules.requireValidCode(subjectCode);
        String normalizedName = SubjectRules.normalizeName(name);
        try {
            return catalog.createSubject(subjectCode, normalizedName, visible, enabled, displayOrder, schoolLevels);
        } catch (DataIntegrityViolationException exception) {
            var duplicate = SubjectRules.duplicateCode();
            duplicate.initCause(exception);
            throw duplicate;
        }
    }

    /** null인 항목은 바꾸지 않는다. */
    public SubjectCatalogData update(String subjectCode, String name, Boolean visible, Boolean enabled,
                                     Integer displayOrder, Set<SchoolLevel> schoolLevels) {
        String normalizedName = name == null ? null : SubjectRules.normalizeName(name);
        return catalog.updateSubject(subjectCode, normalizedName, visible, enabled, displayOrder, schoolLevels)
            .orElseThrow(SubjectRules::notFound);
    }
}
