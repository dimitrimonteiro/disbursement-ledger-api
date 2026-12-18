package com.dimitrimonteiro.disbursement.common;

/** The request conflicts with current state (illegal transition, duplicate). */
public class ConflictException extends DomainException {
    public ConflictException(String message) {
        super(message);
    }
}
