package com.dimitrimonteiro.disbursement.ledger;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Read-only ledger views; balances are derived from journal lines. */
@RestController
@RequestMapping("/api/v1/ledger")
@SecurityRequirement(name = "bearerAuth")
public class LedgerController {

    private final LedgerService ledger;

    public LedgerController(LedgerService ledger) {
        this.ledger = ledger;
    }

    @GetMapping("/accounts")
    List<LedgerDtos.AccountResponse> accounts() {
        return ledger.accounts().stream().map(LedgerDtos.AccountResponse::from).toList();
    }

    @GetMapping("/accounts/{code}/balance")
    LedgerDtos.AccountBalance balance(@PathVariable String code) {
        return ledger.balanceOf(code);
    }

    @GetMapping("/trial-balance")
    LedgerDtos.TrialBalanceSummary trialBalance() {
        return ledger.trialBalanceSummary();
    }
}
