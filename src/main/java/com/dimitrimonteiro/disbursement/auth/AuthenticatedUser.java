package com.dimitrimonteiro.disbursement.auth;

import com.dimitrimonteiro.disbursement.user.Role;
import java.util.UUID;

/** Principal extracted from a verified JWT; never from request parameters. */
public record AuthenticatedUser(UUID userId, String email, Role role) {}
