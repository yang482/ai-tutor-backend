# 학습 API

학생이 사용하는 학습 서버 API입니다. 기본 경로는 `/api/learning/sessions`이며, `{sessionId}`에는 채팅방 역할을 하는 세션의 UUID를 넣습니다. 부모 계정의 API는 [부모 API](parent-api.md), 관리자 서버의 API는 [관리자 API](admin-api.md)에 있습니다.

## 인증

`/api/learning/**`에는 `STUDENT` 역할의 `Authorization: Bearer <accessToken>`을 보냅니다. 다른 역할은 `403`입니다. 로그인, 토큰 갱신, 브라우저의 CSRF·웹 요청 헤더는 [인증 API](auth-api.md)를 따릅니다. WebSocket 구독은 HTTP 헤더 대신 첫 텍스트 프레임으로 토큰을 보냅니다. [세션 변경 구독](#세션-변경-구독)

## 과목과 학습 요청

`GET /api/learning/subjects`는 부모가 학생에게 지정한 과목 중 현재 공개되어 있고 학생의 학교급에 적용되는 과목을 표시 순서와 과목 코드 순으로 반환합니다. 각 항목은 `subjectCode`, `name`, `enabled`를 담고, 지정된 과목이 없으면 `200 []`입니다. 사용 중지 과목도 `enabled: false`로 목록에 남습니다.

학습에는 부모 지정, 학교급 적용, `enabled=true`가 모두 필요합니다. 공개 여부는 목록과 새 지정에만 적용하므로 이미 지정된 과목을 숨겨도 학습할 수 있습니다.

| 요청 | 과목 조건이 맞지 않을 때 |
| --- | --- |
| `POST /` | `subjectCode` 누락·빈 값은 `400`. 없는 과목이나 지정·학교급 조건이 맞지 않는 과목은 `409`. 조건을 충족한 과목이 사용 중지됐으면 `409`와 `code: "SUBJECT_DISABLED"` |
| 학습을 진행하는 `POST` 요청(`/photo`, `/transcriptions`, `/messages/student`, `/messages/{messageId}/reply`) | 사용 중지된 과목은 `409`와 `code: "SUBJECT_DISABLED"`. 사용 중인 과목의 지정·학교급 조건이 맞지 않으면 `403`과 `code: "SUBJECT_NOT_PERMITTED"` |
| 조회, `PUT /{sessionId}/read`, `PATCH /{sessionId}`, `DELETE /{sessionId}`, 세션 변경 구독 | 과목 조건과 관계없이 본인 세션이면 허용 |

AI 호출이 필요한 요청은 응답을 만든 뒤 커밋 전에 과목 조건을 다시 확인합니다. 그사이 사용 중지나 지정 해제가 커밋됐으면 이번 학습을 저장하지 않고 위 오류를 반환합니다. 세션 목록과 상세의 `learningSession.subjectEnabled`는 현재 과목의 사용 여부이고, `learningSession.subjectPermitted`는 부모 지정과 학교급 조건을 충족하는지입니다. 둘 다 `true`이면 학습할 수 있으며, 과목을 숨겨도 두 값은 바뀌지 않습니다. `learningSession.subjectName`은 현재 과목 이름입니다. 지정 해제·숨김·학교급 변경으로 과목 목록에서 빠진 과목의 세션에도 채우므로, 목록에 없는 과목도 이 값으로 표시합니다.

과목 지정은 부모가 [부모 API](parent-api.md#과목-지정)로 관리하고, 과목의 공개·사용 여부는 관리자가 [관리자 API](admin-api.md#과목-카탈로그)로 바꿉니다.

## 세션 엔드포인트

| 메서드와 상대 경로 | 입력 | 성공 응답 |
| --- | --- | --- |
| `POST /` | JSON `{"subjectCode":"math"}` | `201`, 세션과 문제 뷰, `Location` 헤더 |
| `GET /` | `offset` 기본 0, `limit` 기본 50, 허용 범위 1~100 | 로그인한 계정의 세션 배열 |
| `POST /{sessionId}/transcriptions` | multipart 필드 `audio`, 파일당 최대 5MB | `{"messageText":"인식한 학생 음성"}` |
| `POST /{sessionId}/messages/student` | JSON `{"messageText":"학생 메시지"}`, 최대 4,000자 | 저장된 학생 메시지 |
| `POST /{sessionId}/messages/{messageId}/reply` | 없음 | 세션, 입력 메시지, 튜터 응답 |
| `GET /{sessionId}` | 없음 | 세션과 현재 문제 뷰 |
| `GET /{sessionId}/problems/{problemId}/image` | 없음 | 소유한 문제의 저장 이미지 바이트와 `image/jpeg` 또는 `image/png`. 저장 이미지가 없으면 `404` |
| `POST /{sessionId}/photo` | multipart 필드 `photo`, JPEG(`.jpg`, `.jpeg`), PNG, HEIC 또는 HEIF, 파일당 최대 5MB | 판독한 문제와 `REVIEWING_PROBLEM` 상태 |
| `GET /{sessionId}/history` | `offset` 기본 0, `limit` 기본 50, 허용 범위 1~100, `latest` 기본 `false`, `beforeMessageId` 선택 | 단일 채팅 타임라인 배열 |
| `PUT /{sessionId}/read` | JSON `{"messageId":41}` | `204`. 이 메시지까지의 부모 메시지를 읽음으로 기록 |
| `PATCH /{sessionId}` | JSON `{"sessionTitle":"분수 연습"}` | 제목을 변경한 세션과 현재 문제 뷰를 `200`으로 반환. 잘못된 제목은 `400`, 소유한 세션이 없으면 `404` |
| `DELETE /{sessionId}` | 없음 | 세션과 소속 문제·힌트·풀이 시도·대화 이력 삭제 후 `204`, 세션이 없으면 `404` |

### 세션 제목

| 시점 | 제목 규칙 |
| --- | --- |
| 세션 생성 | `새 학습 세션`으로 초기화 |
| 첫 문제 등록 | 줄바꿈과 연속 공백을 한 칸으로 정리한 본문의 앞 100자 사용 |
| 이후 문제 등록 | 첫 문제에서 생성했거나 사용자가 지정한 제목 유지 |
| 사용자 변경 | 앞뒤 공백을 제거한 1~100자 저장. 학습 활동 시각은 그대로 유지 |

세션과 문제 뷰는 `learningSession`과 `problem`을 담습니다. `learningSession.sessionId`는 채팅방 ID이며, `learningSession.state`와 `learningSession.hintCount`는 현재 문제의 진행 상태를 보여줍니다. `learningSession.lastActivityAt`은 마지막 학습 활동 시각(ISO-8601 UTC)입니다. 학생의 질문·풀이·문제 등록이 바꾸며, 제목 변경과 부모 메시지는 바꾸지 않습니다. `learningSession.unreadParentMessages`는 학생이 읽지 않은 부모 메시지 수입니다. 문제에는 `problemId`, `sessionId`, `statement`, `state`, `hintCount`가 포함됩니다. 현재 선택된 문제는 `GET /{sessionId}`의 `problem`에서 확인합니다. 튜터 응답은 `learningSession`, `input`, `reply`를 담습니다. 대화 메시지의 필드는 `messageId`, `role`, `content`이며 역할 값은 `STUDENT`, `TUTOR`, `PARENT`입니다.

| 상태 코드 | 처리 상황 |
| --- | --- |
| 400 | 빈 업로드, 잘못된 텍스트, 유효 범위 밖의 페이지 값, 세션 생성의 과목 코드 누락 |
| 401 | 액세스 토큰이 없거나 유효하지 않음 |
| 403 | 학생 역할이 필요한 학습 API에 다른 역할로 접근, 지정이 해제됐거나 학교급에 적용되지 않는 과목의 학습 진행 |
| 404 | 없는 세션, 다른 사용자의 세션 또는 해당 세션에 속하지 않는 문제 |
| 409 | 현재 학습 단계에서 허용되지 않는 동작, 선택할 수 없는 과목으로 세션 생성, 사용 중지된 과목의 학습 |
| 413 | 업로드 크기 제한 초과 |
| 415 | 지원하지 않는 이미지 형식 |
| 422 | HEIC·HEIF 변환 실패, 문제 판독 불가 또는 판독 결과가 최대 길이를 초과 |
| 502 | AI 호출 실패 또는 빈 응답 |
| 503 | 서버에서 사진 변환에 필요한 임시 파일을 처리할 수 없음 |

## 채팅 연동

1. `POST /{sessionId}/messages/student`에 `messageText`를 보냅니다. 서버는 학생 메시지를 저장하고 `messageId`가 포함된 항목을 반환합니다.
2. 프론트엔드는 저장 응답을 받으면 해당 학생 메시지를 화면에 표시합니다. 이어서 `POST /{sessionId}/messages/{messageId}/reply`를 호출하고 튜터 응답을 기다립니다.
3. 응답이 도착하면 같은 `messageId`의 학생 항목을 `input`으로 갱신하고, `reply`가 있으면 튜터 항목을 추가합니다. 새 문제로 분류된 학생 메시지는 `PROBLEM` 항목으로 갱신될 수 있습니다.

### 세션 변경 구독

1. 웹과 앱은 `/api/learning/sessions/{sessionId}/updates`에 WebSocket을 연결합니다. 브라우저의 별도 오리진은 `LEARNING_ALLOWED_ORIGINS`에 등록합니다.
2. 연결이 열리면 현재 액세스 토큰을 첫 텍스트 프레임으로 보냅니다. 서버가 토큰, 학생 역할과 세션 소유권을 확인하면 `type: "subscribed"`와 `sessionId`를 반환합니다.
3. 저장이 완료되면 서버는 `type: "changed"`, `sessionId`, 저장된 항목의 `messages` 배열과 해당 변경의 `learningSession`을 보냅니다. 학생 메시지만 저장한 경우 `learningSession`은 비어 있을 수 있습니다.
4. 프론트엔드는 구독 확인과 변경 알림을 받거나 앱이 복귀하면 HTTP API로 세션 상세와 기록을 다시 조회합니다. 연결이 끊기는 동안 마지막으로 확인한 기록을 표시하고, 재연결 후 최신 기록으로 갱신합니다.

토큰 만료 또는 로그인 철회 시 서버는 `4401`로 연결을 종료합니다. 학생 역할이나 세션 소유권을 확인할 수 없거나 세션이 삭제되면 `4404`로 종료합니다. 세션에 메시지를 보내거나 문제 상태를 바꾸는 요청에는 HTTP API를 사용합니다.

부모의 세션 열람·구독·메시지는 [부모 API](parent-api.md#세션-열람)에 있습니다.

### 답변 처리와 재시도

| 상황 | 처리 |
| --- | --- |
| 답변 요청 조건 | 대상이 최신 학생 항목이고 아직 문제에 연결되지 않았을 때 처리. 조건이 맞지 않으면 `409` |
| 응답 실패 | 저장된 학생 메시지는 유지. 같은 `messageId`로 재시도하고, 이미 처리됐는지 불확실하면 이력을 조회 |
| 추임새만 입력 | 풀이 중 “음.”이나 “흠…”은 학생 메시지만 저장하고 `200 OK`와 `reply: null` 반환. 튜터 호출, 문제 상태, 힌트 횟수에는 영향 없음. |
| 의도 분류 | 상태, 문제, 최근 대화로 문제 제출·풀이·후속 질문·힌트 요청을 구분. 후속 질문과 확인 질문은 풀이 시도나 힌트 횟수에 반영하지 않음 |
| 실행 프로필 | `openai`와 `ollama`는 AI로 분류·답변. 기본 프로필은 간단한 규칙과 예시 응답 사용 |

### 사진 판독 확인

| 사진 처리 | 규칙 |
| --- | --- |
| 업로드 | JPEG, PNG, HEIC, HEIF 최대 5MB. 형식은 파일 내용으로 판별 |
| 변환 | HEIC·HEIF의 HEVC 정지 이미지는 방향을 반영한 JPEG로 변환. 2,400만 픽셀 초과 또는 변환 실패 시 `422` |
| 메타데이터 | 저장하거나 AI로 보내기 전에 촬영 위치, 기기, 설명을 삭제. JPEG·PNG는 화질을 바꾸지 않고 회전 방향만 남김. 형식이 깨진 사진은 `422` |
| 저장 | 메타데이터를 지운 JPEG·PNG, HEIC·HEIF는 변환한 JPEG |
| 표시 | 이력의 `PROBLEM` 항목에 `hasImage: true`이면 `problemId`로 인증된 이미지 요청. 응답은 `Cache-Control: no-store` |
| 튜터 문맥 | 첫 힌트·추가 힌트·풀이 평가·후속 질문에 현재 문제 텍스트와 저장 이미지를 사용. 이미지가 없으면 텍스트로 처리 |

1. 사진을 `/photo`로 올리고 현재 판독 중인 항목의 `item.messageId`를 받습니다.
2. 확인하려면 해당 ID로 `/messages/{messageId}/reply`를 호출합니다. 서버는 문제를 `SOLVING`으로 전환하고 첫 힌트를 저장합니다.
3. 화면은 `input`으로 같은 문제 항목을 갱신하고 `reply`를 추가합니다.

- 확인 전에 수정한 문제 전문을 보내거나 사진을 다시 올리면 현재 판독 내용을 갱신합니다.
- `/messages/student`로 “맞아요”를 보내도 같은 `PROBLEM` 항목을 반환합니다. 반환된 ID로 답변을 요청합니다.

### 문제 전환과 완료

| 동작 | 처리 |
| --- | --- |
| 세션 시작 | `AWAITING_QUESTION`에서 사진과 텍스트 입력을 받음 |
| 새 문제 | 풀이 중이나 완료 후에도 같은 세션에 등록 가능. 채팅 메시지가 새 문제로 분류되면 `SOLVING`과 힌트 0회로 시작 |
| 이전 문제 | 채팅에서 문제 본문이나 식으로 하나를 특정. 여러 개가 일치하면 지금 문제를 뺀 가장 최근 문제로 돌아가고, 없으면 튜터가 되물음. 답변에 문제 본문을 표시. 기존 상태와 힌트 횟수는 유지 |
| 현재 문제 완료 | 정답을 내거나 “여기까지 할게요”처럼 그만하겠다는 뜻을 채팅으로 보냄. 완료된 문제에 추가 풀이·힌트를 요청하면 튜터가 새 문제를 보내 달라고 답하고 상태는 유지 |

## 채팅 타임라인 조회

| 조회 순서 | 요청 |
| --- | --- |
| 최근 대화 열기 | `latest=true&limit=50` |
| 이전 대화 추가 | 현재 가장 오래된 `messageId`를 `beforeMessageId`로 전달 |
| 처음부터 조회 | `latest`와 `beforeMessageId` 생략 |

응답은 오래된 메시지부터 정렬합니다. ID 커서를 쓰면 새 메시지가 저장되어도 이전 페이지 경계가 유지됩니다.

`GET /api/learning/sessions/{sessionId}/history?latest=true&limit=50`

```json
[
  {
    "messageId": 41,
    "type": "PROBLEM",
    "role": "STUDENT",
    "content": "삼각형의 넓이를 구하세요.",
    "problemId": 17,
    "problemState": "SOLVING",
    "hasImage": true
  },
  {
    "messageId": 42,
    "type": "STUDENT_MESSAGE",
    "role": "STUDENT",
    "content": "맞아요",
    "problemId": null,
    "problemState": null,
    "hasImage": false
  },
  {
    "messageId": 43,
    "type": "TUTOR_MESSAGE",
    "role": "TUTOR",
    "content": "그림에서 밑변과 높이를 찾아볼까?",
    "problemId": null,
    "problemState": null,
    "hasImage": false
  }
]
```

업로드한 사진과 새 문제로 분류된 메시지는 각각 `PROBLEM` 항목 한 건으로 저장합니다. 사진 문제는 판독 직후 `REVIEWING_PROBLEM`으로 표시됩니다. 문제 수정과 확인은 등록 항목의 ID를 유지합니다. `/photo` 응답의 `item`, `/messages/student`의 저장 응답과 `/messages/{messageId}/reply`의 `input`과 `reply`에 서버가 저장한 항목이 포함됩니다. 프론트엔드는 `messageId`를 렌더링 키로 사용하고 `problemId`로 문제와 이미지를 식별합니다.

커서 ID는 조회 범위에서 제외합니다. 최신 메시지를 반영하려면 최신 페이지를 다시 조회합니다.

## 학생 음성 입력

1. 녹음을 `/transcriptions`의 multipart `audio` 필드로 보냅니다. 실제 인코딩에 맞게 `.wav`, `.webm`, `.m4a`, `.mp4`, `.mp3`, `.ogg`, `.flac` 중 확장자를 지정합니다.
2. 서버는 세션 소유권을 확인하고 `messageText`를 반환합니다. 전사 단계에는 음성·메시지 저장이나 튜터 호출이 없습니다.
3. 클라이언트가 전사 텍스트를 [채팅 연동](#채팅-연동) 흐름으로 보냅니다.

| 조건 | 결과 |
| --- | --- |
| 빈 파일 | `400` |
| 지원하지 않는 확장자 | `415` |
| 빈 전사 또는 4,000자 초과 | `422` |
| 전사 비활성 | `503` |
| 제공자 요청 실패 | `502` |

`openai` 프로필의 기본 전사 모델은 `gpt-transcribe`입니다. `OPENAI_TRANSCRIPTION_MODEL`로 변경할 수 있습니다. 다른 프로필의 기본값은 전사 비활성입니다.

## 호출 예시

학습 서버를 실행한 상태에서 셸로 처음부터 끝까지 호출하는 예시입니다. `curl`과 `jq`가 필요합니다. 웹 헤더(`X-AI-Tutor-Web`)를 보내지 않으므로 CSRF 토큰 없이 동작합니다. 같은 로그인 ID로 다시 실행하면 가입과 학생 생성이 `409`이므로 ID를 바꿔 실행합니다.

```sh
API=http://127.0.0.1:8080/api
JSON='Content-Type: application/json'

# 1. 부모 가입과 로그인
curl -s -X POST "$API/auth/register" -H "$JSON" \
  -d '{"loginId":"parent1","nickname":"부모","password":"parent-password"}'
PARENT_TOKEN=$(curl -s -X POST "$API/auth/login" -H "$JSON" \
  -d '{"loginId":"parent1","password":"parent-password"}' | jq -r .accessToken)

# 2. 학생 생성과 학생 로그인
STUDENT_ID=$(curl -s -X POST "$API/parent/students" -H "$JSON" -H "Authorization: Bearer $PARENT_TOKEN" \
  -d '{"loginId":"student1","nickname":"학생","schoolLevel":"ELEMENTARY","grade":3,"password":"student-password"}' | jq -r .studentId)
TOKEN=$(curl -s -X POST "$API/auth/login" -H "$JSON" \
  -d '{"loginId":"student1","password":"student-password"}' | jq -r .accessToken)
AUTH="Authorization: Bearer $TOKEN"

# 3. 부모가 수학을 지정하면 학생이 수학 세션을 만들 수 있습니다.
curl -s -X PUT "$API/parent/students/$STUDENT_ID/subjects" -H "$JSON" -H "Authorization: Bearer $PARENT_TOKEN" \
  -d '{"subjectCodes":["math"]}'
SESSION_ID=$(curl -s -X POST "$API/learning/sessions" -H "$JSON" -H "$AUTH" \
  -d '{"subjectCode":"math"}' | jq -r .learningSession.sessionId)
SESSION="$API/learning/sessions/$SESSION_ID"

# 학생 메시지를 저장한 뒤 그 메시지에 대한 튜터 답변을 요청합니다.
ask() {
  local message_id
  message_id=$(curl -s -X POST "$SESSION/messages/student" -H "$JSON" -H "$AUTH" \
    -d "$(jq -n --arg text "$1" '{messageText: $text}')" | jq -r .messageId)
  curl -s -X POST "$SESSION/messages/$message_id/reply" -H "$AUTH" | jq -r '.reply.content // "(답변 없음)"'
}

# 4. 질문, 풀이, 힌트
ask "24 / 6?"
ask "24 / 6 = 4"
ask "힌트 주세요"

# 5. 대화 이력과 문제 완료, 같은 세션의 다음 문제
curl -s "$SESSION/history?latest=true&limit=50" -H "$AUTH" | jq '.[] | {messageId, type, content}'
ask "여기까지 할게요"
ask "36 / 9?"
curl -s "$SESSION" -H "$AUTH" | jq '.problem | {problemId, statement, state}'
```

사진 문제는 같은 세션에 사진을 올린 뒤, 응답의 `item.messageId`로 답변을 요청해 판독 결과를 확정합니다. 판독 결과를 고치려면 확정하기 전에 수정한 문제 전체를 `ask`로 보냅니다. [사진 판독 확인](#사진-판독-확인)

```sh
PHOTO_MESSAGE_ID=$(curl -s -X POST "$SESSION/photo" -H "$AUTH" -F "photo=@problem.jpg" \
  | jq -r .item.messageId)
curl -s -X POST "$SESSION/messages/$PHOTO_MESSAGE_ID/reply" -H "$AUTH" | jq -r .reply.content
```
