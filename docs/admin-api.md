# 관리자 API

관리자 서버(`:app:admin`, 기본 `127.0.0.1:8081`)는 인증 API와 과목 카탈로그 관리 API만 제공합니다. `/api/auth/me`, `/api/auth/password/change`, `/api/admin/**`는 `ADMIN` 역할만 사용할 수 있고, 그 밖의 경로는 모두 거부합니다. 공개 가입은 없으며 관리자 계정은 [운영 명령](local-development.md#관리자-계정-생성과-비밀번호-재설정)으로 만듭니다.

로그인·갱신·로그아웃과 웹 요청 헤더는 [인증 API](auth-api.md)를 따릅니다. 관리자 서버의 갱신 쿠키는 `aitutor_admin_refresh`, CSRF 쿠키는 `AITUTOR_ADMIN_XSRF_TOKEN`이며, 허용 오리진은 `ADMIN_ALLOWED_ORIGINS`로 설정합니다.

## 과목 카탈로그

| 메서드와 경로 | 요청 | 성공 응답 |
| --- | --- | --- |
| `GET /api/admin/subjects` | 없음 | `200`, 숨긴 과목을 포함한 과목 목록 |
| `POST /api/admin/subjects` | `subjectCode`, `name`, `visible`, `displayOrder`, `schoolLevels` 필수. `enabled`는 생략 시 `true` | `201`, 생성한 과목 |
| `PATCH /api/admin/subjects/{subjectCode}` | `name`, `visible`, `enabled`, `displayOrder`, `schoolLevels` 중 바꿀 필드 | `200`, 수정한 과목 |

과목 항목은 `subjectCode`, `name`, `visible`, `enabled`, `displayOrder`, `schoolLevels`를 담습니다.

| 필드 | 규칙 |
| --- | --- |
| `subjectCode` | 영문 소문자로 시작하는 1~32자의 영문 소문자·숫자·밑줄. 생성 후 바꿀 수 없음 |
| `name` | 연속 공백을 한 칸으로 줄이고 앞뒤 공백을 제거한 1~80자 |
| `visible` | 학생·부모의 과목 목록과 새 지정에 표시할지 여부. 이미 지정된 과목은 숨겨도 학습할 수 있음 |
| `enabled` | 학습 허용 여부. `false`이면 학습을 이어가는 요청이 `409 SUBJECT_DISABLED`. 기존 기록은 계속 조회 가능 |
| `displayOrder` | 0 이상의 정수 |
| `schoolLevels` | `ELEMENTARY`, `MIDDLE`, `HIGH`의 배열. `PATCH`에서는 전체 목록을 교체. 빈 배열은 적용 학교급이 없는 과목 |

`PATCH`에서 생략한 필드는 유지하며, 필드에 `null`을 보내면 `400`입니다. 과목 정보와 학교급 목록은 한 트랜잭션에서 바뀝니다.

| 상태 코드 | 처리 상황 |
| --- | --- |
| 400 | 필수 필드 누락, 잘못된 과목 코드·과목명·표시 순서·학교급, `PATCH`의 허용하지 않는 필드나 `null` 값 |
| 401 | 액세스 토큰 누락·만료 |
| 403 | 관리자가 아닌 계정, CSRF 토큰 누락·불일치 |
| 404 | 없는 과목 코드 |
| 409 | 이미 존재하는 과목 코드 |

## 학습 서버 반영

두 서버는 같은 DB를 사용하므로 관리자 서버에서 커밋한 과목 상태를 학습 서버가 바로 읽습니다.

- 학습 서버는 5초 주기의 WebSocket 접근 권한 확인에서 `enabled` 변경을 감지해 열린 세션 구독에 `changed` 알림을 보냅니다. 화면은 세션 상세의 `subjectEnabled`를 다시 읽습니다.
- 학습 변경을 커밋하기 전에 과목 행을 잠그고 사용 여부를 다시 확인합니다. 사용 중지가 먼저 커밋되면 AI 답변을 기다리던 학습 요청도 저장하지 않고 `409 SUBJECT_DISABLED`를 반환합니다. [저장과 동시 요청](architecture.md#저장과-동시-요청)
- 학생 쪽 과목 조건은 [학습 API의 과목과 학습 요청](learning-api.md#과목과-학습-요청)에 있습니다.
