package com.aitutor.context.learning.problem;

/**
 * 올라온 사진을 판별하고 문제 분석과 저장에 쓸 형식으로 맞춘다. JPEG·PNG는 그대로 두고 HEIC·HEIF는 JPEG로 바꾼다.
 * 지원하지 않는 형식, 읽을 수 없는 사진, 변환을 쓸 수 없는 환경은 {@link com.aitutor.context.learning.LearningException}으로 알린다.
 */
public interface ProblemPhotoNormalizerPort {
    ProblemImageStoragePort.Image normalize(byte[] photo);
}
