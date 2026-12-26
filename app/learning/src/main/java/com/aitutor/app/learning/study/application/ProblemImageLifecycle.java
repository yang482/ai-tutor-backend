package com.aitutor.app.learning.study.application;

import com.aitutor.context.learning.problem.ProblemImageStoragePort;
import com.aitutor.context.learning.problem.ProblemImageStoragePort.Image;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.io.UncheckedIOException;
import java.util.List;
import java.util.Optional;

/**
 * 문제 이미지 파일을 DB 트랜잭션 결과에 맞춰 저장하고 정리한다. 파일 삭제 실패는 학습 흐름을 막지 않고 로그만 남긴다.
 */
@Component
class ProblemImageLifecycle {
    private static final System.Logger LOG = System.getLogger(ProblemImageLifecycle.class.getName());

    private final ProblemImageStoragePort storage;

    ProblemImageLifecycle(ProblemImageStoragePort storage) {
        this.storage = storage;
    }

    Optional<Image> read(String key) {
        return storage.read(key);
    }

    /**
     * 새 이미지를 저장하고 키를 돌려준다. 트랜잭션이 커밋되면 교체된 이미지를, 롤백되면 새 이미지를 지운다.
     * 실행 중인 트랜잭션 안에서 호출해야 한다.
     */
    String replace(Image image, Optional<String> replacedKey) {
        String key = storage.save(image);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_COMMITTED) {
                    replacedKey.ifPresent(ProblemImageLifecycle.this::delete);
                } else if (status == STATUS_ROLLED_BACK) {
                    delete(key);
                }
            }
        });
        return key;
    }

    /** 트랜잭션이 커밋된 뒤 이미지를 지운다. 실행 중인 트랜잭션 안에서 호출해야 한다. */
    void deleteAfterCommit(List<String> keys) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                keys.forEach(ProblemImageLifecycle.this::delete);
            }
        });
    }

    private void delete(String key) {
        try {
            storage.delete(key);
        } catch (UncheckedIOException exception) {
            LOG.log(System.Logger.Level.WARNING, "Could not delete problem image {0}", key);
        }
    }
}
