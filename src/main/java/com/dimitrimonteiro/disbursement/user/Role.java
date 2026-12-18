package com.dimitrimonteiro.disbursement.user;

/**
 * Workflow roles. Segregation of duties (ADR-0001) is about people, not just roles: creator,
 * verifier and approver of one order must be three distinct users, which the database also enforces
 * with CHECK constraints.
 */
public enum Role {
    REQUESTER,
    VERIFIER,
    APPROVER,
    TREASURY,
    AUDITOR
}
