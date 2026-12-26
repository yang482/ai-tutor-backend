package com.aitutor.app.learning.parent.subject.web;

import com.aitutor.app.learning.parent.subject.application.StudentSubjectService;
import com.aitutor.app.learning.parent.subject.web.request.ReplaceStudentSubjectsRequest;
import com.aitutor.app.learning.parent.subject.web.response.StudentSubjectsResponse;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.security.Principal;
import java.util.HashSet;
import java.util.Objects;
import java.util.UUID;

@RestController
@RequestMapping("/api/parent/students/{studentId}/subjects")
public class ParentStudentSubjectController {
    private final StudentSubjectService subjects;

    ParentStudentSubjectController(StudentSubjectService subjects) {
        this.subjects = subjects;
    }

    @GetMapping
    StudentSubjectsResponse get(Principal principal, @PathVariable UUID studentId) {
        return StudentSubjectsResponse.from(subjects.subjects(parentId(principal), studentId));
    }

    @PutMapping
    StudentSubjectsResponse replace(Principal principal, @PathVariable UUID studentId,
                                    @RequestBody ReplaceStudentSubjectsRequest request) {
        var subjectCodes = request.subjectCodes();
        if (subjectCodes == null || subjectCodes.stream().anyMatch(Objects::isNull)
            || new HashSet<>(subjectCodes).size() != subjectCodes.size()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "과목 코드 목록을 중복 없이 보내 주세요.");
        }
        return StudentSubjectsResponse.from(subjects.replace(parentId(principal), studentId, subjectCodes));
    }

    private static UUID parentId(Principal principal) {
        return UUID.fromString(principal.getName());
    }
}
