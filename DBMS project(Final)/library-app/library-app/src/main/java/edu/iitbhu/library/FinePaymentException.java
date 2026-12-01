package edu.iitbhu.library;

public class FinePaymentException extends RuntimeException {

    public FinePaymentException(String message) {
        super(message);
    }

    public FinePaymentException(String message, Throwable cause) {
        super(message, cause);
    }
}
