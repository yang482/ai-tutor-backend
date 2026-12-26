package com.aitutor.context.learning.problem;

import org.springframework.util.MimeType;

import java.util.Optional;

public interface ProblemImageStoragePort {
    record Image(MimeType mediaType, byte[] bytes) { }

    String save(Image image);
    Optional<Image> read(String key);
    void delete(String key);
}
