# 부모 API

학습 서버의 `/api/parent/**`는 `PARENT` 역할만 사용할 수 있습니다. 다른 역할은 `403`입니다. 인증과 웹 요청 헤더는 [인증 API](auth-api.md)를 따릅니다.

학생은 계정을 만든 부모 한 명에게 연결됩니다. 서버는 인증 주체에서 부모 ID를 읽고, 경로의 학생이 그 부모에게 연결되어 있는지 확인합니다. 다른 부모의 학생과 없는 학생은 모두 `404`입니다.

## 학생 계정 관리

| 메서드와 경로 | 요청 | 성공 응답 |
| --- | --- | --- |
| `GET /api/parent/students` | 없음 | `200`, 연결된 학생 목록 |
| `POST /api/parent/students` | `loginId`, `nickname`, `schoolLevel`, `grade`, 초기 `password` | `201`, 생성한 학생 프로필 |
| `PATCH /api/parent/students/{studentId}` | `nickname`, `schoolLevel`, `grade` 중 바꿀 필드 | `200`, 갱신된 학생 프로필 |
| `POST /api/parent/students/{studentId}/password/reset` | `newPassword` | `204`. 학생의 기존 로그인 세션과 토큰 폐기 |

학생 프로필은 `studentId`, `loginId`, `nickname`, `schoolLevel`, `grade`를 담습니다. 로그인 ID는 생성 후 바꿀 수 없습니다.

| 항목 | 규칙 |
| --- | --- |
| 로그인 ID·닉네임 | [인증 API의 입력 규칙](auth-api.md#입력-규칙). 로그인 ID는 부모·관리자 계정과도 겹칠 수 없음 |
| 비밀번호 | [비밀번호 정책](auth-api.md#비밀번호) |
| 학교급과 학년 | `ELEMENTARY`는 1~6학년, `MIDDLE`과 `HIGH`는 1~3학년 |
| 수정 | 생략한 필드는 유지. 수정 후의 학교급·학년 조합 전체를 검증하므로 둘을 함께 바꿀 때는 한 요청으로 보냄. 필드에 `null`을 보내면 `400` |

| 상태 코드 | 처리 상황 |
| --- | --- |
| 400 | 잘못된 로그인 ID·닉네임·비밀번호, 맞지 않는 학교급·학년, 허용하지 않는 필드 |
| 404 | 연결되지 않은 학생 |
| 409 | 이미 사용 중인 로그인 ID |

학교급을 바꾸면 그 학교급에 적용되지 않는 과목은 학생의 과목 목록과 학습에서 빠집니다. 지정 기록은 남습니다. [과목 지정](#과목-지정)

## 과목 지정

부모는 자신이 만든 학생의 과목 지정을 조회하고 한 번에 교체합니다.

| 메서드와 경로 | 요청 | 성공 응답 |
| --- | --- | --- |
| `GET /api/parent/students/{studentId}/subjects` | 없음 | `200`. `eligibleSubjects`는 지금 새로 지정할 수 있는 과목(`subjectCode`, `name`, `enabled`), `assignedSubjectCodes`는 저장된 지정 전체 |
| `PUT /api/parent/students/{studentId}/subjects` | `{"subjectCodes":["math","korean"]}`. 빈 배열은 전체 해제 | `200`, 교체 후 같은 형식. 배열 누락·`null` 항목·중복은 `400`. 지정할 수 없는 코드가 하나라도 있으면 `409`로 전체를 거부하고 기존 지정을 유지 |

새로 지정할 수 있는 과목은 학생의 학교급에 적용되는 공개 과목입니다. 숨김이나 학교급 변경으로 지금은 새로 지정할 수 없는 과목도 이미 지정돼 있으면 교체 요청에 넣어 유지할 수 있습니다. 요청에서 뺀 지정은 삭제되므로 과목을 다시 공개하거나 학교급이 돌아와도 복원되지 않습니다.

학생 쪽 과목 조건과 오류는 [학습 API의 과목과 학습 요청](learning-api.md#과목과-학습-요청)에 있습니다.

## 세션 열람

부모는 연결된 학생의 학습 내역을 완료된 세션까지 읽기 전용으로 봅니다. 진행 중은 세션의 현재 상태(`learningSession.state`)가 `COMPLETED`가 아닌 경우입니다. 기본 경로는 `/api/parent/students/{studentId}/sessions`이고 응답 형식은 [학습 API](learning-api.md)와 같습니다. 과목이 사용 중지됐거나 지정이 해제된 세션도 열람할 수 있습니다. 목록의 상태는 `state`(`COMPLETED`이면 문제 완료)와 `subjectEnabled`로 구분합니다.

| 메서드와 상대 경로 | 입력 | 성공 응답 |
| --- | --- | --- |
| `GET /` | `scope` 기본 `active`, `all`이면 완료된 세션 포함. `offset` 기본 0, `limit` 기본 50, 허용 범위 1~100 | `active`는 진행 중 세션을 세션 ID 순으로, `all`은 전체를 최근 학습 순(`lastActivityAt` 내림차순, 같으면 세션 ID 순)으로 반환. 그 밖의 `scope`는 `400` |
| `GET /{sessionId}` | 없음 | 세션과 현재 문제 뷰 |
| `GET /{sessionId}/history` | 학생 API와 같은 `offset`, `limit`, `latest`, `beforeMessageId` | 학생·튜터·부모 타임라인 |
| `GET /{sessionId}/problems/{problemId}/image` | 없음 | 이미지 바이트와 `Cache-Control: no-store`. 이미지가 없으면 `404` |
| `GET /{sessionId}/problems/{problemId}/hints` | 없음 | 선택한 문제의 힌트를 받은 순서로 담은 배열 `[{"hintNumber":1,"content":"…"}]`. 새 문제의 첫 풀이 안내와 일반 대화는 제외하고, 힌트가 없으면 빈 배열 |
| `POST /{sessionId}/messages` | JSON `{"messageText":"…"}` | `201`, 저장된 부모 메시지. [부모 메시지](#부모-메시지) |
| `GET /{sessionId}/updates` | WebSocket | 학생 구독과 같은 첫 프레임 인증과 `subscribed`·`changed` 메시지 |

서버는 부모 연결, 세션의 학생 소유권, 문제 소속 순으로 확인합니다. 다른 부모의 학생, 학생이 소유하지 않은 세션, 삭제된 세션, 세션에 속하지 않은 문제는 모두 `404`입니다. 부모 계정이 학생 학습 API를 호출하면 `403`입니다.

### 세션 변경 구독

부모 구독은 학생 구독처럼 세션 상태와 관계없이 허용하고, 연결할 때, 변경을 보내기 직전, 5초 주기 검사에서 권한을 다시 확인합니다. 학생이 문제를 마치면 구독을 닫지 않고 `learningSession.state`가 `COMPLETED`인 `changed` 알림을 보냅니다. 같은 세션에서 새 문제를 시작하면 같은 구독으로 이어서 받습니다. 토큰 만료·로그인 철회는 `4401`, 부모가 아닌 계정, 연결되지 않은 학생, 삭제된 세션은 `4404`로 닫습니다. 부모 화면은 `4404`를 받으면 해당 세션을 닫고 목록을 다시 조회합니다. 과목 사용 중지는 `changed` 알림으로 전달하고 구독을 유지합니다.

## 부모 메시지

`POST /api/parent/students/{studentId}/sessions/{sessionId}/messages`에 `{"messageText":"먼저 분모부터 살펴봐."}`를 보냅니다. 앞뒤 공백을 제거한 1~4,000자를 저장하고 `201`로 메시지를 반환합니다. 발신자는 인증된 부모 계정입니다.

- 부모 메시지는 `type: "PARENT_MESSAGE"`, `role: "PARENT"`로 학생과 부모의 타임라인(`history`)과 구독 알림 `messages`에 나타납니다. 학생 화면은 구독 알림을 받는 즉시 표시합니다.
- 세션 상태, 힌트 수, 학습 활동 시각을 바꾸지 않고 AI 프롬프트와 다음 답변 대상에서 제외합니다. 학생이 질문을 저장한 뒤 부모 메시지가 들어와도 `/messages/{messageId}/reply`는 그 질문에 답합니다.
- 학생이 AI 답변을 기다리는 중에도 바로 저장됩니다. 학생 메시지는 답변보다 먼저 저장되므로 타임라인에는 보낸 순서대로 표시됩니다.
- 문제를 완료한 세션에도 보낼 수 있으며 완료 상태는 바뀌지 않습니다.
- 빈 메시지나 4,000자 초과는 `400`, 연결되지 않은 학생·다른 학생의 세션·삭제된 세션은 `404`, 사용 중지된 과목은 `409`와 `code: "SUBJECT_DISABLED"`입니다. 과목 지정이 해제된 세션에도 보낼 수 있습니다.
