package com.aitutor.adapter.ai;

import com.aitutor.context.learning.conversation.ConversationMessage;
import com.aitutor.context.learning.problem.ProblemImageStoragePort.Image;
import com.aitutor.context.learning.session.LearningSession;
import com.aitutor.context.learning.session.StudentSchooling.SchoolLevel;
import com.aitutor.context.learning.session.StudentSchooling;
import com.aitutor.context.learning.tutor.ChatTutorPort.Intent;
import com.aitutor.context.learning.tutor.ProblemAnalysisResult;
import com.aitutor.context.learning.tutor.TutorContext;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.http.MediaType;
import org.springframework.mock.env.MockEnvironment;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OpenAiTutorAdapterTest {
    @Test
    void attachesTheStoredImageWithProblemTextToTutorResponses() {
        var model = mock(ChatModel.class);
        when(model.getOptions()).thenReturn(OpenAiChatOptions.builder().build());
        when(model.call(any(Prompt.class)))
            .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage("도형을 보자.")))));
        var tutor = new OpenAiTutorAdapter(model, new MockEnvironment(),
            new TutorPrompts(new DefaultResourceLoader(), "classpath:/tutor-prompts"));
        byte[] bytes = {(byte) 0x89, 0x50, 0x4e, 0x47};
        var context = new TutorContext("삼각형의 넓이를 구하세요.", List.of(), "높이가 어디야?", "", 0,
            new Image(MediaType.IMAGE_PNG, bytes), new StudentSchooling(SchoolLevel.MIDDLE, 2));

        tutor.generateHint(context);
        tutor.answerQuestion(context);
        tutor.evaluate(context);

        var sent = ArgumentCaptor.forClass(Prompt.class);
        verify(model, times(3)).call(sent.capture());
        assertThat(sent.getAllValues()).allSatisfy(prompt -> {
            assertThat(prompt.getInstructions().getFirst().getText()).contains("중학교 2학년");
            var user = prompt.getUserMessage();
            assertThat(user.getText()).contains(context.problem(), context.input());
            assertThat(user.getMedia()).singleElement().satisfies(media -> {
                assertThat(media.getMimeType()).isEqualTo(MediaType.IMAGE_PNG);
                assertThat(media.getData()).isEqualTo(bytes);
            });
        });
    }

    @Test
    void includesStudentSchoolingAndMapsTheModelResponseWhenReadingTheProblemPhoto() {
        var model = mock(ChatModel.class);
        when(model.getOptions()).thenReturn(OpenAiChatOptions.builder().build());
        when(model.call(any(Prompt.class))).thenReturn(
            new ChatResponse(List.of(new Generation(new AssistantMessage(" 문제 본문\n ")))),
            new ChatResponse(List.of(new Generation(new AssistantMessage(" unreadable\n ")))),
            new ChatResponse(List.of(new Generation(new AssistantMessage("   ")))));
        var tutor = new OpenAiTutorAdapter(model, new MockEnvironment(),
            new TutorPrompts(new DefaultResourceLoader(), "classpath:/tutor-prompts"));

        var schooling = new StudentSchooling(SchoolLevel.HIGH, 1);
        assertThat(tutor.readProblem(MediaType.IMAGE_PNG, new byte[] {1}, schooling))
            .isEqualTo(new ProblemAnalysisResult.Read("문제 본문"));
        assertThat(tutor.readProblem(MediaType.IMAGE_PNG, new byte[] {1}, schooling))
            .isEqualTo(ProblemAnalysisResult.Failure.UNREADABLE);
        assertThat(tutor.readProblem(MediaType.IMAGE_PNG, new byte[] {1}, schooling))
            .isEqualTo(ProblemAnalysisResult.Failure.EMPTY_RESPONSE);

        var sent = ArgumentCaptor.forClass(Prompt.class);
        verify(model, times(3)).call(sent.capture());
        assertThat(sent.getAllValues().getFirst().getInstructions().getFirst().getText())
            .contains("고등학교 1학년", "UNREADABLE");
    }

    @Test
    void includesPreviousTutorQuestionWhenClassifyingShortAnswer() {
        var model = mock(ChatModel.class);
        when(model.getOptions()).thenReturn(OpenAiChatOptions.builder().build());
        when(model.call(any(Prompt.class)))
            .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage("ATTEMPT")))));
        var prompts = new TutorPrompts(new DefaultResourceLoader(), "classpath:/tutor-prompts");
        var tutor = new OpenAiTutorAdapter(model, new MockEnvironment(), prompts);
        String question = "5에 어떤 수를 곱하면 30이 될까요?";
        var context = new TutorContext("30 / 5", List.of(
            new ConversationMessage(ConversationMessage.Role.TUTOR, question)), "6", "", 0, null,
            new StudentSchooling(SchoolLevel.ELEMENTARY, 4));

        assertThat(tutor.classify(LearningSession.State.SOLVING, context)).isEqualTo(Intent.ATTEMPT);
        var sent = ArgumentCaptor.forClass(Prompt.class);
        verify(model).call(sent.capture());
        assertThat(sent.getValue().getInstructions().getFirst().getText()).contains("초등학교 4학년");
        assertThat(sent.getValue().getUserMessage().getText()).contains(question, "학생 입력: 6");
    }
}
