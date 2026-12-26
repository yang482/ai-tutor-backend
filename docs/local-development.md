# 로컬 개발

처음 실행하는 순서는 [README](../README.md#시작하기)에 있습니다. 명령은 macOS·Linux 셸 기준입니다. Windows에서는 `./gradlew` 대신 `.\gradlew.bat`를 사용하고 환경 변수는 `.env`에 적습니다.

## 환경 변수

세 앱은 프로젝트 루트의 `.env`를 읽습니다. 값에 따옴표를 쓰지 않습니다. 실행 환경의 변수가 `.env`보다 우선합니다. IntelliJ에서 실행할 때는 작업 디렉터리를 프로젝트 루트로 지정하세요.

| 환경 변수 | 용도 | 기본값 |
| --- | --- | --- |
| `DB_URL`, `DB_USER` | PostgreSQL 연결 | `jdbc:postgresql://localhost:5432/aitutor`, `aitutor` |
| `DB_PASSWORD` | DB 비밀번호. Compose가 DB를 처음 만들 때도 사용 | 필수 |
| `ADMIN_DB_USER`, `ADMIN_DB_PASSWORD` | 관리자 서버 전용 DB 계정 | 공용 DB 계정 |
| `AITUTOR_AUTH_JWT_KEY`, `AITUTOR_ADMIN_AUTH_JWT_KEY` | 서버별 JWT 서명 키. 32바이트를 Base64로 인코딩한 값이며 서로 다르게 지정 | 필수 |
| `AITUTOR_AUTH_CSRF_ENABLED` | 학습 서버의 CSRF 검증 | `true` |
| `SERVER_ADDRESS` | 학습 서버의 바인딩 주소 | `127.0.0.1` |
| `ADMIN_SERVER_ADDRESS`, `ADMIN_SERVER_PORT` | 관리자 서버의 바인딩 주소와 포트 | `127.0.0.1`, `8081` |
| `LEARNING_ALLOWED_ORIGINS`, `ADMIN_ALLOWED_ORIGINS` | 서버별로 허용할 웹 주소. 쉼표로 구분 | 없음 (교차 출처 거부) |
| `ALLOW_ALL` | `local` 프로필에서만 모든 웹 주소를 허용 | `false` |
| `SPRING_PROFILES_ACTIVE` | `openai` 또는 `ollama`. [AI 프로필](#ai-프로필) | 예시 응답 |
| `OPENAI_API_KEY` | OpenAI API 키 | `openai` 프로필에서 필수 |
| `OPENAI_MODEL`, `OPENAI_TRANSCRIPTION_MODEL` | 튜터 모델(이미지 입력 필요), 음성 전사 모델 | `gpt-6-luna`, `gpt-transcribe` |
| `OLLAMA_BASE_URL`, `OLLAMA_MODEL`, `OLLAMA_TIMEOUT` | Ollama 주소, 모델(이미지 입력 필요), 제한 시간 | `http://localhost:11434/v1`, `gemma4:12b`, `180s` |
| `AITUTOR_AI_PROMPTS_LOCATION` | 외부 튜터 프롬프트 디렉터리. [튜터 프롬프트](#튜터-프롬프트) | 번들 프롬프트 |
| `AITUTOR_STORAGE_ROOT` | 문제 사진 저장 경로 | `../ai-tutor-data/problem-images` |
| `AITUTOR_DEV_LOG_LEVEL` | 요청·보안 필터 로그 수준 | `INFO` |

## 관리자 계정 생성과 비밀번호 재설정

`.env`에 DB 설정과 `AITUTOR_ADMIN_AUTH_JWT_KEY`를 채우고 마이그레이션을 마친 뒤 프로젝트 루트의 터미널에서 실행합니다. 비밀번호는 8~128자로 두 번 입력하며, 대화형 터미널이 아니면 실패합니다.

```sh
./gradlew :app:admin:bootJar
java -jar app/admin/build/libs/admin-1.0.0.jar create-admin admin "관리자"   # create-admin <loginId> <nickname>
java -jar app/admin/build/libs/admin-1.0.0.jar reset-password admin           # reset-password <loginId>
```

`reset-password`는 부모와 관리자 계정에 사용합니다. 재설정하면 그 계정은 모든 기기에서 로그아웃됩니다. 학생 비밀번호는 부모가 재설정합니다.

## AI 프로필

| 프로필 | 사진 판독과 튜터 답변 | 음성 전사 |
| --- | --- | --- |
| 지정 안 함 | 예시 문제와 예시 답변 | 사용 불가 |
| `openai` | OpenAI API | 사용 가능 |
| `ollama` | 로컬 Ollama | 사용 불가 |

```sh
# .env에 OPENAI_API_KEY를 지정한 뒤
SPRING_PROFILES_ACTIVE=openai ./gradlew :app:learning:bootRun

ollama pull gemma4:12b
SPRING_PROFILES_ACTIVE=ollama ./gradlew :app:learning:bootRun
```

두 프로필은 같은 설정을 덮어쓰므로 함께 켜지 마세요. `openai` 프로필은 사진, 문제, 학생 입력, 음성, 최근 대화를 외부 API로 보냅니다.

## 튜터 프롬프트

기본 프롬프트는 [`tutor-prompts`](../adapter/ai/src/main/resources/tutor-prompts)에 있습니다. 빌드하지 않고 바꾸려면 디렉터리 전체를 복사해 수정하고 `AITUTOR_AI_PROMPTS_LOCATION=file:/opt/aitutor/tutor-prompts/`처럼 지정한 뒤 서버를 재시작합니다.

- `{{state}}`, `{{guidance}}` 같은 변수는 지우지 않습니다. 변수나 필수 파일이 빠지면 서버가 시작하지 않습니다.
- `classify.txt`의 분류 이름, `read-problem.txt`의 `UNREADABLE`, `attempt-guidance.txt`의 `CORRECT`는 서버가 읽는 값이므로 유지합니다.

## 테스트

```sh
./gradlew test                      # 전체
./gradlew :app:learning:test        # 한 모듈
RUN_OLLAMA_TESTS=true ./gradlew :app:learning:test --tests '*OllamaPromptTests'
```

통합 테스트는 H2의 PostgreSQL 호환 모드와 예시 AI를 사용합니다. 마지막 명령은 실제 Ollama 모델로 프롬프트를 확인하며, 변수를 지정하지 않으면 건너뜁니다. 잠금이나 SQL을 바꿨다면 PostgreSQL에서도 확인하세요.

## 배포 순서

1. `./gradlew bootJar`로 세 앱의 JAR을 만듭니다.
2. DB 환경 변수를 지정하고 `java -jar app/db-migration/build/libs/db-migration-1.0.0.jar`를 실행합니다. 종료 코드가 `0`인지 확인합니다.
3. 학습 서버와 관리자 서버의 JAR을 시작합니다.
