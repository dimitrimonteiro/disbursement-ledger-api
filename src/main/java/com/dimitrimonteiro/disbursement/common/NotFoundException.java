package com.dimitrimonteiro.disbursement.common;

public class NotFoundException extends DomainException {
    public NotFoundException(String message) {
        super(message);
    }
}
