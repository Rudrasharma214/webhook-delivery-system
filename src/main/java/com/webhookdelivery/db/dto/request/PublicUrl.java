package com.webhookdelivery.db.dto.request;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** The URL must not point to a private or local address. */
@Target({ElementType.FIELD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = PublicUrlValidator.class)
public @interface PublicUrl {

    String message() default "must not point to a private or local address";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
