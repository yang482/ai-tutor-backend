package com.aitutor.app.learning.study.application;

import com.aitutor.context.learning.conversation.ConversationMessage;
import com.aitutor.context.learning.session.LearningSession;

import java.util.List;
import java.util.UUID;

/**
 * 커밋된 세션 변경. 구독 전송은 이 값을 앱의 응답 형식으로 바꿔 보낸다.
 *
 * @param session  변경 후 세션 상태. 학생 메시지만 저장했으면 비어 있다.
 * @param messages 이번 변경에서 저장된 메시지, 저장 순서
 * @param deleted  세션이 삭제됐는지
 */
public record LearningSessionChanged(UUID sessionId, LearningSession session, List<ConversationMessage> messages,
                                     boolean deleted) { }
