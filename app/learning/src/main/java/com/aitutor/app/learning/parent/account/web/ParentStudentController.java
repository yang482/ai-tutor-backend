package com.aitutor.app.learning.parent.account.web;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import com.aitutor.context.account.AccountProfileResult;
import com.aitutor.context.account.AccountService;
import com.aitutor.context.account.SchoolLevel;
import com.aitutor.context.account.student.CreateStudentCommand;
import com.aitutor.context.account.student.UpdateStudentCommand;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/parent/students")
public class ParentStudentController {
    private final AccountService accounts;

    ParentStudentController(AccountService accounts) {
        this.accounts = accounts;
    }

    @GetMapping
    List<StudentResponse> list(Principal principal) {
        return accounts.students(parentId(principal)).stream()
            .map(StudentResponse::from)
            .toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    StudentResponse create(Principal principal, @RequestBody CreateStudentRequest request) {
        return StudentResponse.from(accounts.createStudent(parentId(principal), new CreateStudentCommand(
            request.loginId(), request.nickname(), request.schoolLevel(), request.grade(), request.password())));
    }

    @PatchMapping("/{studentId}")
    StudentResponse update(Principal principal, @PathVariable UUID studentId,
        @RequestBody UpdateStudentRequest request) {
        return StudentResponse.from(accounts.updateStudent(parentId(principal), studentId,
            new UpdateStudentCommand(request.nickname, request.schoolLevel, request.grade)));
    }

    @PostMapping("/{studentId}/password/reset")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void resetPassword(Principal principal, @PathVariable UUID studentId, @RequestBody ResetPasswordRequest request) {
        accounts.resetStudentPassword(parentId(principal), studentId, request.newPassword());
    }

    private static UUID parentId(Principal principal) {
        return UUID.fromString(principal.getName());
    }

    record CreateStudentRequest(String loginId, String nickname, SchoolLevel schoolLevel, Integer grade,
        String password) {
        @JsonAnySetter
        public void rejectUnknownField(String name, Object value) {
            throw new IllegalArgumentException("Unsupported student creation field: " + name);
        }
    }

    static class UpdateStudentRequest {
        private String nickname;
        private SchoolLevel schoolLevel;
        private Integer grade;

        @JsonSetter(nulls = Nulls.FAIL)
        public void setNickname(String nickname) {
            this.nickname = nickname;
        }

        @JsonSetter(nulls = Nulls.FAIL)
        public void setSchoolLevel(SchoolLevel schoolLevel) {
            this.schoolLevel = schoolLevel;
        }

        @JsonSetter(nulls = Nulls.FAIL)
        public void setGrade(Integer grade) {
            this.grade = grade;
        }

        @JsonAnySetter
        public void rejectUnknownField(String name, Object value) {
            throw new IllegalArgumentException("Unsupported student update field: " + name);
        }
    }

    record ResetPasswordRequest(String newPassword) { }

    record StudentResponse(UUID studentId, String loginId, String nickname, SchoolLevel schoolLevel, Integer grade) {
        static StudentResponse from(AccountProfileResult profile) {
            return new StudentResponse(profile.accountId(), profile.loginId(), profile.nickname(),
                profile.schoolLevel(), profile.grade());
        }
    }
}
