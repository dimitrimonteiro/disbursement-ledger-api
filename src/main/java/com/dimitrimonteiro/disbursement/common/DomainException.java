package com.dimitrimonteiro.disbursement.common;

/** Base type for expected domain failures mapped to RFC 7807 problems. */
public abstract class DomainException extends RuntimeException {
    protected DomainException(String message) {
        super(message);
    }
}
