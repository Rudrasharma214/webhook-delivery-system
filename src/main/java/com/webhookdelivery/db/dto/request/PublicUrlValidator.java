package com.webhookdelivery.db.dto.request;

import com.webhookdelivery.util.NetworkAddresses;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import java.net.URI;
import java.net.UnknownHostException;
import org.springframework.beans.factory.annotation.Value;

/** Rejects private addresses at registration; the HTTP client checks again on every delivery. */
public class PublicUrlValidator implements ConstraintValidator<PublicUrl, String> {

    private final boolean allowPrivateUrls;

    public PublicUrlValidator(@Value("${webhook.delivery.allow-private-urls}") boolean allowPrivateUrls) {
        this.allowPrivateUrls = allowPrivateUrls;
    }

    @Override
    public boolean isValid(String url, ConstraintValidatorContext context) {
        if (url == null || allowPrivateUrls) {
            return true;
        }
        try {
            String host = URI.create(url).getHost();
            return host == null || !NetworkAddresses.isPrivateHost(host);
        } catch (IllegalArgumentException | UnknownHostException e) {
            // Format is @URL's job, and a host that does not resolve yet is checked again at delivery.
            return true;
        }
    }
}
