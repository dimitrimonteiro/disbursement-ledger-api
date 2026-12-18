package com.dimitrimonteiro.disbursement.common;

/**
 * Authenticated, but not allowed to perform this step — most importantly a segregation-of-duties
 * violation (e.g. creator trying to verify own order).
 */
public class ForbiddenException extends DomainException {
    public ForbiddenException(String message) {
        super(message);
    }
}
