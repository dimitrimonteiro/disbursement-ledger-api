package com.dimitrimonteiro.disbursement.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.dimitrimonteiro.disbursement.ledger.LedgerAccount;
import com.dimitrimonteiro.disbursement.ledger.LedgerAccountRepository;
import com.dimitrimonteiro.disbursement.ledger.LedgerService;
import com.dimitrimonteiro.disbursement.user.AppUser;
import com.dimitrimonteiro.disbursement.user.AppUserRepository;
import com.dimitrimonteiro.disbursement.user.Role;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/**
 * Full workflow over HTTP on H2 (no Docker needed). The PostgreSQL-only invariants
 * (triggers/CHECKs) are proven by the Testcontainers ITs in CI.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
@Transactional
class DisbursementApiTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired AppUserRepository users;
    @Autowired LedgerAccountRepository accounts;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired JdbcTemplate jdbc;
    @jakarta.persistence.PersistenceContext jakarta.persistence.EntityManager em;

    private String requesterToken;
    private String verifierToken;
    private String approverToken;
    private String treasuryToken;
    private String auditorToken;

    @BeforeEach
    void seed() throws Exception {
        accounts.save(
                new LedgerAccount(
                        UUID.randomUUID(), LedgerService.CASH, "Cash", LedgerAccount.Type.ASSET));
        accounts.save(
                new LedgerAccount(
                        UUID.randomUUID(),
                        LedgerService.COMMITMENTS_PAYABLE,
                        "Commitments Payable",
                        LedgerAccount.Type.LIABILITY));
        accounts.save(
                new LedgerAccount(
                        UUID.randomUUID(),
                        LedgerService.ACCOUNTS_PAYABLE,
                        "Accounts Payable",
                        LedgerAccount.Type.LIABILITY));
        accounts.save(
                new LedgerAccount(
                        UUID.randomUUID(),
                        LedgerService.PROGRAM_EXPENSE,
                        "Program Expense",
                        LedgerAccount.Type.EXPENSE));
        requesterToken = createUserAndLogin("requester@test.example", Role.REQUESTER);
        verifierToken = createUserAndLogin("verifier@test.example", Role.VERIFIER);
        approverToken = createUserAndLogin("approver@test.example", Role.APPROVER);
        treasuryToken = createUserAndLogin("treasury@test.example", Role.TREASURY);
        auditorToken = createUserAndLogin("auditor@test.example", Role.AUDITOR);
    }

    @Test
    void fullCyclePostsBalancedLedgerAndAuditTrail() throws Exception {
        String id = createOrder("cycle-1", "12500.00");
        transition(id, "submit", requesterToken, "COMMITTED");
        transition(id, "verify", verifierToken, "VERIFIED");
        transition(id, "approve", approverToken, "APPROVED");
        transition(id, "settle", treasuryToken, "SETTLED");

        mvc.perform(
                        get("/api/v1/payment-orders/" + id + "/journal-entries")
                                .header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].entryType").value("COMMITMENT"))
                .andExpect(jsonPath("$[2].entryType").value("SETTLEMENT"));

        mvc.perform(
                        get("/api/v1/payment-orders/" + id + "/audit-trail")
                                .header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(5));

        mvc.perform(
                        get("/api/v1/ledger/trial-balance")
                                .header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balanced").value(true))
                .andExpect(jsonPath("$.totalDebit").value(37500.00));

        // Cash was credited 12,500: balance in normal (debit) direction is negative.
        mvc.perform(
                        get("/api/v1/ledger/accounts/1100/balance")
                                .header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(-12500.00));
    }

    @Test
    void idempotentCreateReplaysAndRejectsDifferentPayload() throws Exception {
        String first = createOrder("same-key", "500.00");
        String replay = createOrderExpecting("same-key", "500.00", 200);
        assertThat(replay).isEqualTo(first);
        mvc.perform(
                        post("/api/v1/payment-orders")
                                .header("Authorization", "Bearer " + requesterToken)
                                .header("Idempotency-Key", "same-key")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(orderJson("999.00")))
                .andExpect(status().isConflict());
    }

    @Test
    void rolesAreEnforcedAndAuditorIsReadOnly() throws Exception {
        String id = createOrder("roles-1", "100.00");
        // Requester cannot verify (wrong role), auditor cannot write at all.
        mvc.perform(
                        post("/api/v1/payment-orders/" + id + "/verify")
                                .header("Authorization", "Bearer " + requesterToken))
                .andExpect(status().isForbidden());
        mvc.perform(
                        post("/api/v1/payment-orders")
                                .header("Authorization", "Bearer " + auditorToken)
                                .header("Idempotency-Key", "auditor-1")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(orderJson("100.00")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/payment-orders")).andExpect(status().isUnauthorized());
    }

    @Test
    void rejectAndReversePostCompensatingEntries() throws Exception {
        String rejected = createOrder("reject-1", "700.00");
        transition(rejected, "submit", requesterToken, "COMMITTED");
        mvc.perform(
                        post("/api/v1/payment-orders/" + rejected + "/reject")
                                .header("Authorization", "Bearer " + verifierToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"reason\":\"Missing delivery proof\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"));

        String settled = createOrder("reverse-1", "300.00");
        transition(settled, "submit", requesterToken, "COMMITTED");
        transition(settled, "verify", verifierToken, "VERIFIED");
        transition(settled, "approve", approverToken, "APPROVED");
        transition(settled, "settle", treasuryToken, "SETTLED");
        mvc.perform(
                        post("/api/v1/payment-orders/" + settled + "/reverse")
                                .header("Authorization", "Bearer " + treasuryToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"reason\":\"Paid to wrong synthetic payee\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REVERSED"));

        // History was compensated, never deleted: ledger still balances and
        // cash is back to zero (the only settlement was reversed).
        mvc.perform(
                        get("/api/v1/ledger/trial-balance")
                                .header("Authorization", "Bearer " + auditorToken))
                .andExpect(jsonPath("$.balanced").value(true));
        mvc.perform(
                        get("/api/v1/ledger/accounts/1100/balance")
                                .header("Authorization", "Bearer " + auditorToken))
                .andExpect(jsonPath("$.balance").value(0));
    }

    @Test
    void overdueOrderCanBeEscalatedOnce() throws Exception {
        String id = createOrder("sla-1", "100.00");
        transition(id, "submit", requesterToken, "COMMITTED");
        // Flush + clear so JPA auto-flush cannot overwrite the JDBC update.
        em.flush();
        em.clear();
        jdbc.update(
                "UPDATE payment_orders SET sla_due_at = TIMESTAMP '2020-01-01 00:00:00' WHERE id = ?",
                UUID.fromString(id));
        mvc.perform(
                        get("/api/v1/payment-orders?overdue=true")
                                .header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].overdue").value(true));
        transition(id, "escalate", approverToken, "COMMITTED");
        mvc.perform(
                        post("/api/v1/payment-orders/" + id + "/escalate")
                                .header("Authorization", "Bearer " + approverToken))
                .andExpect(status().isConflict());
    }

    private String createUserAndLogin(String email, Role role) throws Exception {
        users.save(
                new AppUser(
                        UUID.randomUUID(),
                        email,
                        passwordEncoder.encode("Demo123!"),
                        "Demo " + role,
                        role));
        String body =
                mvc.perform(
                                post("/api/v1/auth/login")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                "{\"email\":\""
                                                        + email
                                                        + "\",\"password\":\"Demo123!\"}"))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        return json.readTree(body).get("accessToken").asText();
    }

    private String orderJson(String amount) {
        return """
                {"payeeName":"Synthetic Supplier Ltd","payeeTaxId":"00.000.000/0001-00",
                 "description":"Synthetic services","budgetLine":"BL-2026-OPS-01",
                 "amount":%s,"currency":"BRL"}"""
                .formatted(amount);
    }

    private String createOrder(String key, String amount) throws Exception {
        return createOrderExpecting(key, amount, 201);
    }

    private String createOrderExpecting(String key, String amount, int expected) throws Exception {
        String body =
                mvc.perform(
                                post("/api/v1/payment-orders")
                                        .header("Authorization", "Bearer " + requesterToken)
                                        .header("Idempotency-Key", key)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(orderJson(amount)))
                        .andExpect(status().is(expected))
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        JsonNode node = json.readTree(body);
        return node.get("id").asText();
    }

    private void transition(String id, String action, String token, String expectedStatus)
            throws Exception {
        mvc.perform(
                        post("/api/v1/payment-orders/" + id + "/" + action)
                                .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(expectedStatus));
    }
}
