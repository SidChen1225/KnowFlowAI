package com.knowflow.document.service;

/**
 * Raised when a worker no longer owns the task fence, for example after stale
 * recovery has handed it to another worker. The pipeline transaction is rolled
 * back and the message must not be treated as a business failure.
 */
public class StaleTaskException extends RuntimeException {

    public StaleTaskException(Long taskId) {
        super("Document task is no longer owned by this worker: " + taskId);
    }
}
