package com.dimitrimonteiro.disbursement.it;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Proves the invariants hold in PostgreSQL itself, bypassing the Java layer: even raw SQL cannot
 * break segregation of duties, unbalance the ledger, rewrite history, or post the same lifecycle
 * step twice.
 */
class DatabaseInvariantsIT extends AbstractPostgresIT {

    private static final UUID REQUESTER = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa1");
    private static final UUID CASH = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbb1");
    private static final UUID SETTLED_ORDER =
            UUID.fromString("cccccccc-cccc-cccc-cccc-ccccccccccc1");

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    @Test
    void seedTrialBalanceIsBalanced() throws Exception {
        String token = login("auditor@demo.example");
        mvc.perform(get("/api/v1/ledger/trial-balance").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balanced").value(true));
    }

    @Test
    void segregationOfDutiesCheckRejectsCreatorAsVerifier() {
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "UPDATE payment_orders SET verified_by = created_by WHERE id = ?",
                                        SETTLED_ORDER))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void unbalancedJournalEntryIsRejectedAtCommit() {
        UUID entryId = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO journal_entries (id, payment_order_id, entry_type, memo, posted_by)"
                        + " VALUES (?, ?, 'SETTLEMENT_REVERSAL', 'unbalanced probe', ?)",
                entryId,
                SETTLED_ORDER,
                REQUESTER);
        // One lone debit line: the deferred constraint trigger fires when
        // this statement's transaction commits.
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "INSERT INTO journal_lines (journal_entry_id, account_id, debit, credit)"
                                                + " VALUES (?, ?, 100.00, 0)",
                                        entryId,
                                        CASH))
                .isInstanceOf(DataAccessException.class);
        // The empty probe entry stays: journal entries are append-only, and
        // with no lines it cannot affect the trial balance.
    }

    @Test
    void auditTrailAndJournalAreAppendOnly() {
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "UPDATE audit_events SET detail = 'rewritten' WHERE payment_order_id = ?",
                                        SETTLED_ORDER))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "DELETE FROM journal_lines WHERE journal_entry_id IN"
                                                + " (SELECT id FROM journal_entries WHERE payment_order_id = ?)",
                                        SETTLED_ORDER))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void sameLifecycleStepCannotPostTwice() {
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "INSERT INTO journal_entries (payment_order_id, entry_type, memo, posted_by)"
                                                + " VALUES (?, 'SETTLEMENT', 'double settle probe', ?)",
                                        SETTLED_ORDER,
                                        REQUESTER))
                .isInstanceOf(DataAccessException.class);
    }

    private String login(String email) throws Exception {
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
}
