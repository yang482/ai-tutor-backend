package com.aitutor.context.learning.internal.persistence;

import com.aitutor.context.learning.conversation.ConversationMessage;
import com.aitutor.shared.persistence.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.util.UUID;

@Entity
@Table(name = "conversation_message")
public class ConversationMessageEntity extends AuditedEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long messageId;

    @Column(name = "session_id", nullable = false)
    private UUID sessionId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private ConversationMessage.Role role;

    @Column(nullable = false, columnDefinition = "text")
    private String content;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "problem_id")
    private ProblemEntity problem;

    @Column(name = "sender_account_id")
    private UUID senderAccountId;

    protected ConversationMessageEntity() { }

    public static ConversationMessageEntity fromDomain(UUID sessionId, ConversationMessage conversationMessage) {
        return new ConversationMessageEntity(sessionId, conversationMessage);
    }

    public static ConversationMessageEntity parentMessage(UUID sessionId, UUID parentId, String content) {
        var entity = new ConversationMessageEntity(sessionId,
            new ConversationMessage(ConversationMessage.Role.PARENT, content));
        entity.senderAccountId = parentId;
        return entity;
    }

    private ConversationMessageEntity(UUID sessionId, ConversationMessage conversationMessage) {
        this.sessionId = sessionId;
        role = conversationMessage.role();
        content = conversationMessage.content();
    }

    public void linkProblem(ProblemEntity problem) {
        this.problem = problem;
        content = problem.toDomain().statement();
    }

    public ConversationMessage toDomain() {
        if (problem == null) {
            return new ConversationMessage(messageId, role, content);
        }
        var current = problem.toDomain();
        return new ConversationMessage(messageId, role, current.statement(), current.problemId(),
            current.state(), problem.sourceImageKey() != null);
    }
}
