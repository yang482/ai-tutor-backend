package com.aitutor;

import com.aitutor.adapter.ai.OpenAiTutorAdapter;
import com.aitutor.adapter.ai.TutorPrompts;
import com.aitutor.context.learning.conversation.ConversationMessage.Role;
import com.aitutor.context.learning.conversation.ConversationMessage;
import com.aitutor.context.learning.session.LearningSession;
import com.aitutor.context.learning.tutor.ChatTutorPort.Intent;
import com.aitutor.context.learning.tutor.TutorContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.model.openai.autoconfigure.OpenAiChatAutoConfiguration;
import org.springframework.ai.model.tool.autoconfigure.ToolCallingAutoConfiguration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfEnvironmentVariable(named = "RUN_OLLAMA_TESTS", matches = "true")
@SpringBootTest(classes = OllamaPromptTests.PromptConfiguration.class,
    webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("ollama")
class OllamaPromptTests {
    @Configuration(proxyBeanMethods = false)
    @ImportAutoConfiguration({OpenAiChatAutoConfiguration.class, ToolCallingAutoConfiguration.class})
    @Import({OpenAiTutorAdapter.class, TutorPrompts.class})
    static class PromptConfiguration {
    }

    @Autowired
    ChatModel model;

    @Autowired
    OpenAiTutorAdapter tutor;

    @Test
    void returnsTextFromOllamaPrompt() {
        var chat = ChatClient.create(model);
        long started = System.nanoTime();
        try {
            String answer = chat.prompt()
                .user("24를 6으로 나누면 얼마인가요? 한 문장으로 답해 주세요.")
                .call().content();
            assertThat(answer).isNotBlank();
            System.out.println("Ollama reply: " + answer);
        } finally {
            System.out.println("Ollama prompt elapsed: " + Duration.ofNanos(System.nanoTime() - started));
        }
    }

    @Test
    void classifiesQuestionThroughOllama() {
        var context = new TutorContext("", List.of(), "24를 6으로 나누면 얼마인가요?", "", 0);
        long started = System.nanoTime();
        try {
            var intent = tutor.classify(LearningSession.State.AWAITING_QUESTION, context);
            System.out.println("Ollama classification: " + intent);
            assertThat(intent).isEqualTo(Intent.PROBLEM);
        } finally {
            System.out.println("Ollama classification elapsed: " + Duration.ofNanos(System.nanoTime() - started));
        }
    }

    @Test
    void classifiesShortAnswerAfterLongHistory() {
        var conversationMessages = new ArrayList<ConversationMessage>();
        for (int turn = 0; turn < 5; turn++) {
            conversationMessages.add(new ConversationMessage(Role.STUDENT, "문제의 수를 어떻게 묶어야 하나요?"));
            conversationMessages.add(new ConversationMessage(Role.TUTOR,
                "나눗셈은 물건을 같은 수로 묶거나 똑같이 나누어 주는 계산이에요. "
                    + "전체 수와 한 묶음에 들어가는 수를 확인해 보세요. "));
        }
        conversationMessages.add(new ConversationMessage(Role.STUDENT, "그러면 몇 묶음인지 세면 되나요?"));
        conversationMessages.add(new ConversationMessage(Role.TUTOR,
            "6개씩 묶을 때마다 남은 사과 개수를 확인해 보세요. ".repeat(16)
                + "24개를 6개씩 묶으면 몇 묶음인가요?"));

        var context = new TutorContext("사과 24개를 6개씩 묶으면 몇 묶음인가요?", conversationMessages, "4요", "", 0);
        long started = System.nanoTime();
        try {
            var intent = tutor.classify(LearningSession.State.SOLVING, context);
            System.out.println("Ollama classification with conversationMessages: " + intent);
            assertThat(intent).isEqualTo(Intent.ATTEMPT);
        } finally {
            System.out.println("Ollama classification elapsed: " + Duration.ofNanos(System.nanoTime() - started));
        }
    }
}
