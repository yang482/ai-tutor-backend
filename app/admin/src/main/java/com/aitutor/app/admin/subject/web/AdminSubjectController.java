package com.aitutor.app.admin.subject.web;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import com.aitutor.app.admin.subject.application.AdminSubjectService;
import com.aitutor.context.account.SchoolLevel;
import com.aitutor.context.catalog.SubjectCatalogData;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

@RestController
@RequestMapping("/api/admin/subjects")
public class AdminSubjectController {
    private final AdminSubjectService subjects;

    AdminSubjectController(AdminSubjectService subjects) {
        this.subjects = subjects;
    }

    @GetMapping
    List<SubjectCatalogData> list() {
        return subjects.list();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    SubjectCatalogData create(@RequestBody CreateRequest request) {
        if (request.name() == null || request.visible() == null || request.displayOrder() == null
            || request.schoolLevels() == null) {
            throw badRequest("과목명, 공개 여부, 표시 순서, 학교급을 입력해 주세요.");
        }
        return subjects.create(request.subjectCode(), request.name(), request.visible(),
            !Boolean.FALSE.equals(request.enabled()), parseOrder(request.displayOrder()),
            parseSchoolLevels(request.schoolLevels()));
    }

    @PatchMapping("/{subjectCode}")
    SubjectCatalogData update(@PathVariable String subjectCode, @RequestBody UpdateRequest request) {
        return subjects.update(subjectCode, request.name, request.visible, request.enabled,
            parseOrder(request.displayOrder), parseSchoolLevels(request.schoolLevels));
    }

    private static Integer parseOrder(JsonNode order) {
        if (order == null) {
            return null;
        }
        if (!order.isIntegralNumber() || !order.canConvertToInt() || order.intValue() < 0) {
            throw badRequest("표시 순서는 0 이상의 정수여야 합니다.");
        }
        return order.intValue();
    }

    private static Set<SchoolLevel> parseSchoolLevels(Set<String> levels) {
        if (levels == null) {
            return null;
        }
        var schoolLevels = EnumSet.noneOf(SchoolLevel.class);
        try {
            for (var level : levels) {
                schoolLevels.add(SchoolLevel.valueOf(level));
            }
        } catch (IllegalArgumentException exception) {
            throw badRequest("지원하지 않는 학교급입니다.");
        }
        return schoolLevels;
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    record CreateRequest(String subjectCode, String name, Boolean visible,
                         Boolean enabled, JsonNode displayOrder,
                         @JsonSetter(contentNulls = Nulls.FAIL) Set<String> schoolLevels) { }

    static class UpdateRequest {
        private String name;
        private Boolean visible;
        private Boolean enabled;
        private JsonNode displayOrder;
        private Set<String> schoolLevels;

        @JsonSetter(nulls = Nulls.FAIL)
        public void setName(String name) {
            this.name = name;
        }

        @JsonSetter(nulls = Nulls.FAIL)
        public void setVisible(Boolean visible) {
            this.visible = visible;
        }

        @JsonSetter(nulls = Nulls.FAIL)
        public void setEnabled(Boolean enabled) {
            this.enabled = enabled;
        }

        @JsonSetter(nulls = Nulls.FAIL)
        public void setDisplayOrder(JsonNode displayOrder) {
            this.displayOrder = displayOrder;
        }

        @JsonSetter(nulls = Nulls.FAIL, contentNulls = Nulls.FAIL)
        public void setSchoolLevels(Set<String> schoolLevels) {
            this.schoolLevels = schoolLevels;
        }

        @JsonAnySetter
        public void rejectUnknownField(String field, Object value) {
            throw new IllegalArgumentException("Unsupported subject update field: " + field);
        }
    }
}
