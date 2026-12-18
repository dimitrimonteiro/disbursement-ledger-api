package com.dimitrimonteiro.disbursement.ledger;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class LedgerDtos {

    private LedgerDtos() {}

    public record AccountResponse(String code, String name, String type) {
        public static AccountResponse from(LedgerAccount account) {
            return new AccountResponse(
                    account.getCode(), account.getName(), account.getType().name());
        }
    }

    /**
     * Balance is reported in the account's normal direction: positive means the account holds value
     * (asset/expense debited, liability credited).
     */
    public record AccountBalance(
            String code,
            String name,
            String type,
            BigDecimal totalDebit,
            BigDecimal totalCredit,
            BigDecimal balance) {}

    public record TrialBalanceSummary(
            List<AccountBalance> accounts,
            BigDecimal totalDebit,
            BigDecimal totalCredit,
            boolean balanced) {}

    public record JournalLineResponse(UUID accountId, BigDecimal debit, BigDecimal credit) {}

    public record JournalEntryResponse(
            UUID id,
            String entryType,
            String memo,
            UUID postedBy,
            Instant postedAt,
            List<JournalLineResponse> lines) {

        public static JournalEntryResponse from(JournalEntry entry) {
            return new JournalEntryResponse(
                    entry.getId(),
                    entry.getEntryType().name(),
                    entry.getMemo(),
                    entry.getPostedBy(),
                    entry.getPostedAt(),
                    entry.getLines().stream()
                            .map(
                                    l ->
                                            new JournalLineResponse(
                                                    l.getAccountId(), l.getDebit(), l.getCredit()))
                            .toList());
        }
    }
}
