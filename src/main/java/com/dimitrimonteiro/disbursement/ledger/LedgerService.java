package com.dimitrimonteiro.disbursement.ledger;

import com.dimitrimonteiro.disbursement.common.NotFoundException;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Posts balanced double-entry journal entries for each lifecycle step.
 *
 * <pre>
 * COMMITMENT  (empenho):    Dr 5100 Program Expense     / Cr 2100 Commitments Payable
 * VERIFICATION (liquidacao): Dr 2100 Commitments Payable / Cr 2200 Accounts Payable
 * SETTLEMENT  (pagamento):  Dr 2200 Accounts Payable    / Cr 1100 Cash
 * </pre>
 *
 * Reversals post the mirror image as a new entry; originals are immutable (append-only triggers).
 * Balance is validated here for a fast, clear error and again by a deferred constraint trigger at
 * COMMIT.
 */
@Service
public class LedgerService {

    public static final String CASH = "1100";
    public static final String COMMITMENTS_PAYABLE = "2100";
    public static final String ACCOUNTS_PAYABLE = "2200";
    public static final String PROGRAM_EXPENSE = "5100";

    private final LedgerAccountRepository accounts;
    private final JournalEntryRepository entries;

    public LedgerService(LedgerAccountRepository accounts, JournalEntryRepository entries) {
        this.accounts = accounts;
        this.entries = entries;
    }

    @Transactional
    public JournalEntry postCommitment(
            UUID orderId, String protocol, BigDecimal amount, UUID actor) {
        return post(
                orderId,
                EntryType.COMMITMENT,
                "Budget commitment (empenho) for " + protocol,
                actor,
                List.of(debit(PROGRAM_EXPENSE, amount), credit(COMMITMENTS_PAYABLE, amount)));
    }

    @Transactional
    public JournalEntry postVerification(
            UUID orderId, String protocol, BigDecimal amount, UUID actor) {
        return post(
                orderId,
                EntryType.VERIFICATION,
                "Delivery verified (liquidacao) for " + protocol,
                actor,
                List.of(debit(COMMITMENTS_PAYABLE, amount), credit(ACCOUNTS_PAYABLE, amount)));
    }

    @Transactional
    public JournalEntry postSettlement(
            UUID orderId, String protocol, BigDecimal amount, UUID actor) {
        return post(
                orderId,
                EntryType.SETTLEMENT,
                "Payment settled (pagamento) for " + protocol,
                actor,
                List.of(debit(ACCOUNTS_PAYABLE, amount), credit(CASH, amount)));
    }

    /**
     * Compensates a rejected order. From COMMITTED the open leg is Commitments Payable; from
     * VERIFIED it is Accounts Payable. Either way the expense is credited back and the payable is
     * extinguished.
     */
    @Transactional
    public JournalEntry postCommitmentReversal(
            UUID orderId, String protocol, BigDecimal amount, UUID actor, boolean wasVerified) {
        String payable = wasVerified ? ACCOUNTS_PAYABLE : COMMITMENTS_PAYABLE;
        return post(
                orderId,
                EntryType.COMMITMENT_REVERSAL,
                "Commitment reversed (rejection) for " + protocol,
                actor,
                List.of(debit(payable, amount), credit(PROGRAM_EXPENSE, amount)));
    }

    /** Compensates a settled payment: cash returns, the payable is reinstated. */
    @Transactional
    public JournalEntry postSettlementReversal(
            UUID orderId, String protocol, BigDecimal amount, UUID actor) {
        return post(
                orderId,
                EntryType.SETTLEMENT_REVERSAL,
                "Settlement reversed for " + protocol,
                actor,
                List.of(debit(CASH, amount), credit(ACCOUNTS_PAYABLE, amount)));
    }

    private JournalEntry post(
            UUID orderId, EntryType type, String memo, UUID actor, List<JournalLine> lines) {
        BigDecimal debits =
                lines.stream().map(JournalLine::getDebit).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal credits =
                lines.stream().map(JournalLine::getCredit).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (lines.size() < 2 || debits.compareTo(credits) != 0 || debits.signum() <= 0) {
            throw new IllegalStateException(
                    "Refusing to post an unbalanced journal entry: " + memo);
        }
        JournalEntry entry = new JournalEntry(orderId, type, memo, actor);
        lines.forEach(entry::addLine);
        return entries.save(entry);
    }

    private JournalLine debit(String accountCode, BigDecimal amount) {
        return JournalLine.debit(accountId(accountCode), amount);
    }

    private JournalLine credit(String accountCode, BigDecimal amount) {
        return JournalLine.credit(accountId(accountCode), amount);
    }

    private UUID accountId(String code) {
        return accounts.findByCode(code)
                .map(LedgerAccount::getId)
                .orElseThrow(() -> new NotFoundException("Ledger account not found: " + code));
    }

    @Transactional(readOnly = true)
    public List<LedgerDtos.AccountBalance> trialBalance() {
        return entries.totalsByAccount().stream().map(LedgerService::toBalance).toList();
    }

    @Transactional(readOnly = true)
    public LedgerDtos.AccountBalance balanceOf(String code) {
        return trialBalance().stream()
                .filter(b -> b.code().equals(code))
                .findFirst()
                .orElseThrow(() -> new NotFoundException("Ledger account not found: " + code));
    }

    @Transactional(readOnly = true)
    public LedgerDtos.TrialBalanceSummary trialBalanceSummary() {
        BigDecimal debits = entries.totalDebits();
        BigDecimal credits = entries.totalCredits();
        return new LedgerDtos.TrialBalanceSummary(
                trialBalance(), debits, credits, debits.compareTo(credits) == 0);
    }

    @Transactional(readOnly = true)
    public List<LedgerAccount> accounts() {
        return accounts.findAllByOrderByCodeAsc();
    }

    @Transactional(readOnly = true)
    public List<JournalEntry> entriesForOrder(UUID orderId) {
        return entries.findByPaymentOrderIdOrderByPostedAtAsc(orderId);
    }

    private static LedgerDtos.AccountBalance toBalance(Object[] row) {
        String code = (String) row[0];
        String name = (String) row[1];
        LedgerAccount.Type type = (LedgerAccount.Type) row[2];
        BigDecimal debit = (BigDecimal) row[3];
        BigDecimal credit = (BigDecimal) row[4];
        BigDecimal balance = type.isDebitNormal() ? debit.subtract(credit) : credit.subtract(debit);
        return new LedgerDtos.AccountBalance(code, name, type.name(), debit, credit, balance);
    }
}
