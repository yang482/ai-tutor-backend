package com.aitutor.context.catalog;

import com.aitutor.context.account.SchoolLevel;

import java.util.List;

public record SubjectCatalogData(String subjectCode, String name, boolean visible, boolean enabled, int displayOrder,
                                 List<SchoolLevel> schoolLevels) { }
