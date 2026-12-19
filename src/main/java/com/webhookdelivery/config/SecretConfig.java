package com.webhookdelivery.config;

import com.webhookdelivery.util.SecretCipher;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class SecretConfig {

    /** Startup fails without a long enough key, so secrets are never saved unprotected. */
    @Bean
    public SecretCipher secretCipher(@Value("${webhook.secret.encryption-key}") String encryptionKey) {
        return new SecretCipher(encryptionKey);
    }
}
