package com.aitutor.context.account.student;

import com.aitutor.context.account.SchoolLevel;

public record CreateStudentCommand(String loginId, String nickname, SchoolLevel schoolLevel, Integer grade,
    String password) { }
