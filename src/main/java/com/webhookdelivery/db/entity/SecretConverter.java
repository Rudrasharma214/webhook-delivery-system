package com.webhookdelivery.db.entity;

import com.webhookdelivery.util.SecretCipher;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/** Encrypts a column on write and decrypts it on read. */
@Converter
public class SecretConverter implements AttributeConverter<String, String> {

    private final SecretCipher secretCipher;

    public SecretConverter(SecretCipher secretCipher) {
        this.secretCipher = secretCipher;
    }

    @Override
    public String convertToDatabaseColumn(String secret) {
        return secret == null ? null : secretCipher.encrypt(secret);
    }

    @Override
    public String convertToEntityAttribute(String stored) {
        return stored == null ? null : secretCipher.decrypt(stored);
    }
}
