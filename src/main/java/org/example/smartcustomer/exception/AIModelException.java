package org.example.smartcustomer.exception;

public class AIModelException extends BusinessException {

    public AIModelException(String message) {
        super(message, "AI_MODEL_001");
    }

    public AIModelException(String message, Throwable cause) {
        super(message + ": " + cause.getMessage(), "AI_MODEL_001");
    }
}