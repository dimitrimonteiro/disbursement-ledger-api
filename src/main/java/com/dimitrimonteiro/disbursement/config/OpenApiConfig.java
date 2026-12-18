package com.dimitrimonteiro.disbursement.config;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import org.springframework.context.annotation.Configuration;

@Configuration
@OpenAPIDefinition(
        info =
                @Info(
                        title = "Disbursement Ledger API",
                        version = "0.1.0",
                        description =
                                "Public disbursement workflow (commitment -> verification ->"
                                        + " approval -> settlement) with segregation of duties, an"
                                        + " append-only audit trail and a double-entry ledger."
                                        + " Synthetic demo data only. Log in via POST"
                                        + " /api/v1/auth/login and send the JWT as a Bearer token."))
@SecurityScheme(
        name = "bearerAuth",
        type = SecuritySchemeType.HTTP,
        scheme = "bearer",
        bearerFormat = "JWT")
public class OpenApiConfig {}
