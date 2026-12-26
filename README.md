# AI 튜터 백엔드

[![CI](https://github.com/yang482/ai-tutor-backend/actions/workflows/ci.yml/badge.svg)](https://github.com/yang482/ai-tutor-backend/actions/workflows/ci.yml)

초·중·고 학생이 텍스트 질문이나 문제 사진으로 학습을 시작하고, 풀이 피드백과 단계별 힌트를 받는 AI 튜터의 백엔드입니다. 학생·부모용 학습 웹과 관리자 웹은 [프론트엔드 저장소](https://github.com/yang482/ai-tutor-frontend)에 있습니다.

> [!IMPORTANT]
> 학습과 참고용으로 공개한 프로젝트이며, 운영 중인 서비스가 아닙니다.
>
> - 실제 학생에게 제공하려면 개인정보 보호, 보호자 동의, 보안을 운영자가 직접 준비하고 책임져야 합니다. [운영 전 확인](#운영-전-확인)과 [알려진 제한](#알려진-제한)을 먼저 읽어 주세요.
> - AI의 문제 판독, 힌트, 정답 판정은 틀릴 수 있습니다. 학생이 쓰기 전에 답변 품질을 검수하고, AI 답변이 틀릴 수 있다고 이용자에게 알려 주세요.
> - AI 호출 횟수에 제한이 없습니다. 외부에 공개하면 API 요금이 크게 나올 수 있습니다.

## 주요 기능

- 텍스트, 문제 사진, 음성으로 시작하는 학습 세션
- 정답을 바로 알려 주지 않는 풀이 피드백과 단계별 힌트
- 부모의 학생 계정 관리, 과목 지정, 학습 열람과 메시지
- 관리자의 과목 카탈로그 관리
- OpenAI 또는 Ollama 연동. API 키 없이 예시 응답으로도 실행 가능

## 시작하기

JDK 25와 Docker Compose가 필요합니다.

```sh
cp .env.example .env
openssl rand -base64 32   # AITUTOR_AUTH_JWT_KEY
openssl rand -base64 32   # AITUTOR_ADMIN_AUTH_JWT_KEY
```

`.env`에 두 키와 `DB_PASSWORD`를 채운 뒤 실행합니다. 두 서버는 각각 다른 터미널에서 실행하세요. PostgreSQL 18이 이미 있으면 Compose 대신 `DB_URL`, `DB_USER`를 맞춰 쓸 수 있습니다.

```sh
docker compose up -d
./gradlew :app:db-migration:bootRun
./gradlew :app:learning:bootRun   # http://127.0.0.1:8080
./gradlew :app:admin:bootRun      # http://127.0.0.1:8081
```

Windows에서는 `.\gradlew.bat`를 사용합니다. 학습 웹에서는 부모로 가입한 뒤 학생을 추가합니다. 관리자 웹에 쓸 계정은 [운영 명령](docs/local-development.md#관리자-계정-생성과-비밀번호-재설정)으로 만듭니다. 실제 AI를 연결하려면 [AI 프로필](docs/local-development.md#ai-프로필)을 켭니다.

## 구조

| 경로 | 역할 |
| --- | --- |
| `app` | 학습 서버, 관리자 서버, DB 마이그레이션 |
| `context` | 계정, 과목, 학습 영역 |
| `adapter` | AI, 이미지 변환, 파일 저장소 연동 |
| `shared` | 공용 웹·영속성 코드 |
| `system-tests` | 서버 분리와 모듈 경계 테스트 |

## 테스트

```sh
./gradlew test
```

## 문서

- [기능 명세](docs/specification.md) — 역할별 기능과 규칙, 미구현 범위
- [로컬 개발](docs/local-development.md) — 환경 변수, 관리자 계정, AI 프로필, 배포 순서
- [아키텍처](docs/architecture.md) — 모듈 구조, 동시 요청 처리, 코드 규칙
- API — [인증](docs/auth-api.md) · [학습](docs/learning-api.md) · [부모](docs/parent-api.md) · [관리자](docs/admin-api.md)

## 운영 전 확인

이 저장소에는 아동 개인정보 처리 정책이 포함되어 있지 않습니다. 실제 학생에게 서비스하려면 동의, 보관 기간, 삭제 절차, 외부 AI 전송 범위를 직접 정해야 합니다. `openai` 프로필은 사진, 문제, 학생 입력, 음성, 최근 대화를 외부 API로 전송합니다.

## 알려진 제한

- AI 응답을 기다리는 동안 DB 연결을 하나씩 점유합니다. 여러 학생이 동시에 답변을 기다리면 다른 요청이 늦어지거나 실패할 수 있습니다.
- 요청 제한은 연결된 IP를 기준으로 합니다. 리버스 프록시 뒤에서는 전체 이용자가 한도를 나눠 씁니다. AI 호출 횟수에는 제한이 없습니다.

## 기여

[기여 안내](CONTRIBUTING.md)를 참고하세요. 보안 취약점은 [보안 정책](SECURITY.md)에 따라 비공개로 신고해 주세요.

## 라이선스

[Apache License 2.0](LICENSE)

외부 라이브러리에는 각자의 라이선스가 적용됩니다. HEIC·HEIF 변환에 사용하는 [Openize.HEIC](https://github.com/openize-com/openize-heic-java)는 제3자 특허가 적용되는 HEVC/H.265 기술을 포함합니다. 이 프로젝트의 라이선스는 해당 특허 사용권을 제공하지 않으므로, 배포하거나 서비스할 때 필요한 허가를 직접 확인하세요.
