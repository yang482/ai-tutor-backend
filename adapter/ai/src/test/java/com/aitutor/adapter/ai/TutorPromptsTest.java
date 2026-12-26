package com.aitutor.adapter.ai;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.DefaultResourceLoader;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TutorPromptsTest {
    private final DefaultResourceLoader resources = new DefaultResourceLoader();

    @Test
    void rendersBundledPrompts() {
        var prompts = new TutorPrompts(resources, "classpath:/tutor-prompts");

        assertThat(prompts.render(TutorPrompts.Key.CLASSIFY, "SOLVING"))
            .contains("세션 상태는 SOLVING이다", "UNCLEAR").doesNotContain("{{");
        assertThat(prompts.render(TutorPrompts.Key.ANSWER_QUESTION,
            prompts.render(TutorPrompts.Key.FOLLOW_UP_GUIDANCE))).contains("정답이나 전체 풀이");
        assertThat(prompts.render(TutorPrompts.Key.RESPOND, "첫 단계를 질문하라"))
            .contains("정답이나 전체 풀이", "첫 단계를 질문하라");
        assertThat(prompts.render(TutorPrompts.Key.READ_PROBLEM)).contains("UNREADABLE");
    }

    @Test
    void validatesExternalPromptsOnLoad(@TempDir Path directory) throws Exception {
        String location = directory.toUri().toString();
        var classify = directory.resolve("classify.txt");

        assertThatThrownBy(() -> new TutorPrompts(resources, location))
            .hasMessageContaining("Cannot read tutor prompt").hasMessageContaining("classify.txt");

        Files.writeString(classify, "  ");
        assertThatThrownBy(() -> new TutorPrompts(resources, location))
            .hasMessageContaining("Empty tutor prompt body");

        Files.writeString(classify, "상태: {{unknown}}");
        assertThatThrownBy(() -> new TutorPrompts(resources, location))
            .hasMessageContaining("Unknown or malformed tutor prompt variable");

        Files.writeString(classify, "상태 분류");
        assertThatThrownBy(() -> new TutorPrompts(resources, location))
            .hasMessageContaining("Missing tutor prompt variable {{state}}");

        Files.writeString(classify, "현재 상태: {{state}}");
        Files.writeString(directory.resolve("answer-question.txt"), "답변: {{guidance}}");
        Files.writeString(directory.resolve("follow-up-guidance.txt"), "후속 답변 지침");
        Files.writeString(directory.resolve("read-problem.txt"), "사진 판독 지침");
        Files.writeString(directory.resolve("respond.txt"), "힌트: {{guidance}}");
        assertThat(new TutorPrompts(resources, location).render(TutorPrompts.Key.CLASSIFY, "SOLVING"))
            .isEqualTo("현재 상태: SOLVING");
    }
}
