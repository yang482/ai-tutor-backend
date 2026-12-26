package com.aitutor.adapter.ai;

import com.aitutor.context.learning.session.StudentSchooling;
import com.aitutor.context.learning.tutor.TutorGuidancePort;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.Map;

@Component
public class TutorPrompts implements TutorGuidancePort {
    enum Key {
        CLASSIFY("classify", "{{state}}"),
        ANSWER_QUESTION("answer-question", "{{guidance}}"),
        FOLLOW_UP_GUIDANCE("follow-up-guidance", ""),
        READ_PROBLEM("read-problem", ""),
        RESPOND("respond", "{{guidance}}"),
        STUDENT_SCHOOLING("student-schooling", "{{schooling}}", true),
        SUBJECT_SCOPE("subject-scope-guidance", "{{subject}}", true),
        FIRST_HINT("first-hint-guidance", "", true),
        HINT_FOCUS("hint-focus-guidance", "", true),
        HINT_STRATEGY("hint-strategy-guidance", "", true),
        HINT_NEXT_STEP("hint-next-step-guidance", "", true),
        ATTEMPT("attempt-guidance", "", true);

        private final String fileName;
        private final String placeholder;
        private final boolean useBundledDefault;

        Key(String name, String placeholder) {
            this(name, placeholder, false);
        }

        Key(String name, String placeholder, boolean useBundledDefault) {
            this.fileName = name + ".txt";
            this.placeholder = placeholder;
            this.useBundledDefault = useBundledDefault;
        }
    }

    private static final String BUNDLED_DIRECTORY = "classpath:/tutor-prompts/";

    private final Map<Key, String> templates = new EnumMap<>(Key.class);

    public TutorPrompts(ResourceLoader resources,
                        @Value("${aitutor.ai.prompts.location:classpath:/tutor-prompts}") String location) {
        String directory = location.endsWith("/") ? location : location + "/";
        for (Key key : Key.values()) {
            String path = directory + key.fileName;
            var resource = resources.getResource(path);
            if (key.useBundledDefault && !resource.exists()) {
                path = BUNDLED_DIRECTORY + key.fileName;
                resource = resources.getResource(path);
            }
            String template;
            try {
                template = resource.getContentAsString(StandardCharsets.UTF_8).stripTrailing();
            } catch (IOException e) {
                throw new IllegalStateException("Cannot read tutor prompt: " + path, e);
            }
            validate(key, template, path);
            templates.put(key, template);
        }
    }

    @Override
    public String subjectScope(String subject) {
        return render(Key.SUBJECT_SCOPE, subject);
    }

    @Override
    public String firstHint() {
        return render(Key.FIRST_HINT);
    }

    @Override
    public String hint(int hintsAlreadyGiven) {
        return render(switch (hintsAlreadyGiven) {
            case 0 -> Key.HINT_FOCUS;
            case 1 -> Key.HINT_STRATEGY;
            default -> Key.HINT_NEXT_STEP;
        });
    }

    @Override
    public String attempt() {
        return render(Key.ATTEMPT);
    }

    String render(Key key) {
        return templates.get(key);
    }

    String render(Key key, String value) {
        return render(key).replace(key.placeholder, value);
    }

    String withStudentSchooling(String instructions, StudentSchooling studentSchooling) {
        if (studentSchooling == null) {
            return instructions;
        }
        return instructions + "\n" + studentSchoolingInstruction(studentSchooling);
    }

    String studentSchoolingInstruction(StudentSchooling studentSchooling) {
        String school = switch (studentSchooling.schoolLevel()) {
            case ELEMENTARY -> "초등학교";
            case MIDDLE -> "중학교";
            case HIGH -> "고등학교";
        };
        return render(Key.STUDENT_SCHOOLING, school + " " + studentSchooling.grade() + "학년");
    }

    private static void validate(Key key, String template, String path) {
        boolean hasPlaceholder = !key.placeholder.isEmpty();
        String body = hasPlaceholder ? template.replace(key.placeholder, "") : template;
        if (body.contains("{{") || body.contains("}}")) {
            throw new IllegalStateException("Unknown or malformed tutor prompt variable: " + path);
        }
        if (body.isBlank()) {
            throw new IllegalStateException("Empty tutor prompt body: " + path);
        }
        if (hasPlaceholder && !template.contains(key.placeholder)) {
            throw new IllegalStateException("Missing tutor prompt variable " + key.placeholder + ": " + path);
        }
    }
}
