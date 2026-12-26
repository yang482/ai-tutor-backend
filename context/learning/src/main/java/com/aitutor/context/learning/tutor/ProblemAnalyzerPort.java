package com.aitutor.context.learning.tutor;

import com.aitutor.context.learning.session.StudentSchooling;
import org.springframework.util.MimeType;

public interface ProblemAnalyzerPort {
    ProblemAnalysisResult readProblem(MimeType mediaType, byte[] photo, StudentSchooling studentSchooling);
}
