package com.aitutor.app.learning.tutor;

import com.aitutor.context.learning.session.LearningSession;
import com.aitutor.context.learning.session.StudentSchooling;
import com.aitutor.context.learning.tutor.AnswerEvaluatorPort;
import com.aitutor.context.learning.tutor.ChatTutorPort;
import com.aitutor.context.learning.tutor.HintGeneratorPort;
import com.aitutor.context.learning.tutor.ProblemAnalysisResult;
import com.aitutor.context.learning.tutor.ProblemAnalyzerPort;
import com.aitutor.context.learning.tutor.TutorContext;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.util.MimeType;

@Component
@Profile("!openai & !ollama")
public class SampleTutorAdapter implements ProblemAnalyzerPort, HintGeneratorPort, AnswerEvaluatorPort, ChatTutorPort {
    @Override
    public Intent classify(LearningSession.State sessionState, TutorContext context) {
        String input = context.input();
        if (input.contains("돌아가") || input.contains("돌아오")
            || input.contains("이전 문제") && (input.contains("다시") || input.contains("이어서"))) {
            return Intent.SELECT_PROBLEM;
        }
        boolean hasNumber = input.chars().anyMatch(Character::isDigit);
        if (sessionState == LearningSession.State.REVIEWING_PROBLEM && input.matches("(네|맞아요|맞습니다)[.!]?")) {
            return Intent.CONFIRM;
        }
        if (sessionState == LearningSession.State.SOLVING || sessionState == LearningSession.State.COMPLETED) {
            if (input.startsWith("새 문제") || input.matches("\\d+\\s*[+*/÷×-]\\s*\\d+\\s*[?？]")) {
                return Intent.PROBLEM;
            }
            if (input.contains("힌트")) return Intent.HINT;
            if (input.contains("왜") || input.contains("어떻게") || input.endsWith("?")) return Intent.FOLLOW_UP;
            return hasNumber || input.contains("정답") ? Intent.ATTEMPT : Intent.UNCLEAR;
        }
        return hasNumber || input.contains("풀어") || input.endsWith("?") ? Intent.PROBLEM : Intent.UNCLEAR;
    }

    @Override
    public String answerQuestion(TutorContext context) {
        return "어느 풀이 단계가 궁금해? 같이 살펴보자.";
    }

    @Override
    public ProblemAnalysisResult readProblem(MimeType mediaType, byte[] photo, StudentSchooling studentSchooling) {
        return new ProblemAnalysisResult.Read("[로컬 예시] 사과가 8개 있어요. 3개를 먹으면 몇 개가 남을까요?");
    }

    @Override
    public String generateHint(TutorContext context) {
        return switch (context.hintsAlreadyGiven()) {
            case 0 -> "문제에서 알고 있는 숫자와 구해야 하는 것은 무엇일까?";
            case 1 -> "문제에 나오는 양을 그림으로 그려 볼까?";
            default -> "그림에서 처음 양이 어떻게 바뀌었는지 표시해 볼까?";
        };
    }

    @Override
    public String evaluate(TutorContext context) {
        return "어떤 방법으로 풀었는지 한 단계씩 설명해 볼까?";
    }
}
