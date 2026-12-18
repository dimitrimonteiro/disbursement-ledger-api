package com.dimitrimonteiro.disbursement;

import com.dimitrimonteiro.disbursement.config.JwtProperties;
import com.dimitrimonteiro.disbursement.config.WorkflowProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

// No UserDetailsService: authentication is JWT-based (see ADR-0003), so the
// auto-configured in-memory user with a generated password must not exist.
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
@EnableConfigurationProperties({JwtProperties.class, WorkflowProperties.class})
public class DisbursementApplication {

    public static void main(String[] args) {
        SpringApplication.run(DisbursementApplication.class, args);
    }
}
