package com.aitutor.context.account.student;

import com.aitutor.context.account.SchoolLevel;

public record UpdateStudentCommand(String nickname, SchoolLevel schoolLevel, Integer grade) { }
