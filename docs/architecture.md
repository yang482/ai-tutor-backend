# 아키텍처

Java 25, Spring Boot 4.2, Spring AI 2.1, PostgreSQL 18을 사용하는 모듈형 모놀리스입니다. 학습 서버와 관리자 서버는 DB를 공유하고 각각 따로 실행합니다.

## 모듈

| Gradle 프로젝트 | 역할 |
| --- | --- |
| `:app:learning` | 학습 서버. 부모 가입, 학생 계정 관리, 학습·부모 API와 WebSocket |
| `:app:admin` | 관리자 서버. 과목 카탈로그 API와 관리자 계정 명령 |
| `:app:db-migration` | Flyway 마이그레이션을 적용하고 종료 |
| `:context:account` | 계정, 로그인 세션, 토큰 |
| `:context:catalog` | 과목과 학생별 과목 지정 |
| `:context:learning` | 세션, 문제, 대화 모델과 상태 전이. AI·이미지·저장소 연동 포트 |
| `:adapter:ai` | OpenAI와 Ollama 연동 |
| `:adapter:image` | 문제 사진의 메타데이터 제거, HEIC·HEIF를 JPEG로 변환 |
| `:adapter:storage` | 문제 사진을 로컬 디스크에 저장 |
| `:shared:web` | 두 서버가 함께 쓰는 인증 API, JWT, CORS |
| `:shared:persistence` | 감사 컬럼 매핑 |
| `:system-tests` | 서버 격리와 모듈 경계 테스트 |

```text
app:learning ─→ context:learning ─→ context:catalog ─→ context:account
app:admin    ─→ context:catalog, context:account
app:*        ─→ shared:web (db-migration 제외)
adapter:*    ─→ context:learning
```

`context` 모듈은 `app`, `adapter`, `shared:web`을 참조하지 않습니다. 각 모듈의 `internal` 패키지는 모듈 밖에서 쓰지 않습니다. `ModuleBoundaryTests`가 이 규칙을 검사합니다.

## 학습 요청의 흐름

1. `LearningController`가 요청을 `LearningOrchestrator`에 전달합니다.
2. 오케스트레이터가 세션을 잠그고, `ChatTutorPort`로 메시지의 의도(새 문제, 풀이, 힌트, 후속 질문 등)를 분류합니다.
3. 현재 상태에서 허용되는 의도이면 문제 등록, 풀이 평가, 힌트 중 하나를 실행하고 대화를 저장합니다.
4. 커밋한 뒤 `LearningSessionSockets`가 변경을 구독자에게 보냅니다. 롤백된 변경은 보내지 않습니다.

`openai`와 `ollama` 프로필이 모두 꺼져 있으면 `SampleTutorAdapter`가 예시 응답으로 AI를 대신합니다.

## 학습 서버와 관리자 서버

| 구분 | 학습 서버 | 관리자 서버 |
| --- | --- | --- |
| 로그인할 수 있는 역할 | `PARENT`, `STUDENT` | `ADMIN` |
| 서명 키 | `AITUTOR_AUTH_JWT_KEY` | `AITUTOR_ADMIN_AUTH_JWT_KEY` |
| JWT 발급처, 대상 | `ai-tutor`, `ai-tutor-learning-api` | `ai-tutor-admin`, `ai-tutor-admin-api` |
| 갱신 쿠키, CSRF 쿠키 | `aitutor_refresh`, `XSRF-TOKEN` | `aitutor_admin_refresh`, `AITUTOR_ADMIN_XSRF_TOKEN` |

한 서버에서 받은 토큰은 다른 서버에서 쓸 수 없습니다. 두 서버는 시작할 때 JPA로 스키마를 검증하며, 스키마 변경은 `:app:db-migration`만 합니다.

관리자가 과목을 바꾸면 학습 서버는 공유 DB에서 바로 읽습니다. 열려 있는 WebSocket에는 5초 주기의 권한 확인에서 변경을 감지해 알립니다.

## 저장과 동시 요청

- **세션 잠금** — 학습 상태를 바꾸는 트랜잭션은 세션 행을 잠그고 AI 호출이 끝날 때까지 유지합니다. 같은 세션을 바꾸는 요청은 순서대로 처리됩니다. 조회는 잠그지 않으므로 답변을 기다리는 동안에도 응답합니다.
- **과목 조건 재확인** — 커밋 직전에 학생 계정 행과 과목 행을 차례로 잠그고 과목 조건을 다시 확인합니다. AI 응답을 기다리는 동안 과목이 중지되거나 지정이 해제되면 저장하지 않습니다.
- **부모 메시지** — 세션 행을 잠그지 않고 추가하므로 학생이 답변을 기다리는 중에도 저장됩니다. 세션 잠금은 PostgreSQL의 `FOR NO KEY UPDATE`여야 합니다. `FOR UPDATE`로 바꾸면 부모 메시지가 함께 기다립니다.
- **문제 사진** — 메타데이터를 지운 사진(HEIC·HEIF는 변환한 JPEG)을 저장하고, DB에는 파일 키만 저장합니다. 교체·삭제된 파일은 커밋 후에, 새 파일은 롤백되면 지웁니다.
- **대화 문맥** — 튜터 답변에는 최근 대화 12개, 의도 분류에는 4개를 사용하며 부모 메시지는 제외합니다.

## 코드 규칙

- 도메인 모델은 `record`로 만들고, JPA 엔티티와의 변환은 `internal.persistence`에서 합니다.
- 외부 연동 인터페이스는 `context` 모듈에 `<역할>Port`로, 구현은 `adapter` 모듈에 둡니다.
- 한 서버에서만 쓰는 서비스는 그 앱의 `application` 패키지에 둡니다. 컨트롤러는 저장소와 포트를 직접 쓰지 않습니다.
- 공개 API의 필드나 오류를 바꾸면 API 문서도 함께 고칩니다.
- 스키마는 새 Flyway 파일로만 바꿉니다. 이미 적용된 마이그레이션 파일은 수정하지 않습니다.
- 모든 테이블에 감사 컬럼 `created_at`, `updated_at`(`timestamp with time zone`)과 `created_by`, `updated_by`(`varchar(255)`)를 `NOT NULL`로 둡니다. 사용자가 없는 작업은 `system`으로 기록합니다. JPA 벌크 수정이나 직접 SQL에서는 값을 명시합니다.
- 로그에는 문제 사진의 내용과 학생 입력 전체를 남기지 않습니다. AI 호출이 실패하면 예외 메시지 대신 종류와 발생 위치만 기록합니다.
