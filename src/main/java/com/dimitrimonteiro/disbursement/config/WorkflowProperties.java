package com.dimitrimonteiro.disbursement.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** SLA budget (calendar days) for each workflow stage. */
@ConfigurationProperties(prefix = "app.workflow")
public record WorkflowProperties(
        Integer verificationSlaDays, Integer approvalSlaDays, Integer settlementSlaDays) {

    public WorkflowProperties {
        if (verificationSlaDays == null) {
            verificationSlaDays = 5;
        }
        if (approvalSlaDays == null) {
            approvalSlaDays = 3;
        }
        if (settlementSlaDays == null) {
            settlementSlaDays = 2;
        }
    }
}
