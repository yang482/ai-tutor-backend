# HEIC 방향 테스트 픽스처

## 출처와 검증 범위

[생성 스크립트](../../../../tools/generate-heic-fixtures.py)는 외부 이미지 없이 128×64 RGB 픽셀을 만듭니다. 왼쪽 절반은 빨간색, 오른쪽 절반은 파란색이며 90도 시계 방향 회전 후 각각 위와 아래에 표시됩니다.

| 파일 | 방향 정보 | 검증 |
| --- | --- | --- |
| `rotated.heic` | 컨테이너의 `irot`와 EXIF Orientation 6 | 두 정보가 함께 있어도 한 번만 회전 |
| `exif-oriented.heic` | EXIF Orientation 6 | 컨테이너 회전 정보가 없는 이미지의 EXIF 처리 |

## 재생성 순서

1. 프로젝트 루트에서 Python 3.9 가상환경에 고정 버전의 생성 의존성을 설치합니다.

   ```sh
   fixture_env="$(mktemp -d)"
   python3 -m venv "$fixture_env"
   "$fixture_env/bin/python" -m pip install --only-binary=:all: Pillow==11.3.0 pillow-heif==1.1.1
   ```

2. 스크립트를 실행해 두 파일을 다시 만듭니다.

   ```sh
   "$fixture_env/bin/python" adapter/image/tools/generate-heic-fixtures.py
   ```

3. Java 25로 방향 변환 테스트와 HEIC·HEIF 업로드 테스트를 실행합니다.

   ```sh
   sh ./gradlew :adapter:image:test \
     :app:learning:test --tests com.aitutor.LearningFlowTests.convertsHeicAndHeifUploadsBeforeProblemAnalysis
   ```

macOS arm64 휠의 libheif 1.20.2와 x265 4.1+1로 생성했습니다. 동일 환경에서 연속 생성한 파일의 SHA-256이 일치했습니다. 다른 플랫폼이나 인코더 빌드에서는 파일 바이트가 달라질 수 있으며, 방향 정보와 변환 결과는 테스트로 확인합니다.
