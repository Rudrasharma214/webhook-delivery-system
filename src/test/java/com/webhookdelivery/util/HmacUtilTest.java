package com.webhookdelivery.util;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class HmacUtilTest {

    @Test
    void signsTimestampDotBodyWithHmacSha256() {
        assertThat(HmacUtil.sign("whsec_test", "1700000000", "{\"a\":1}"))
                .isEqualTo("sha256=38877139021993b830af32feea6e18a8da83eb2f6e49ee50bd9e4cf4ca4d3789");
    }

    @Test
    void anyChangeToSecretTimestampOrBodyChangesTheSignature() {
        String original = HmacUtil.sign("secret", "1", "{}");

        assertThat(HmacUtil.sign("other", "1", "{}")).isNotEqualTo(original);
        assertThat(HmacUtil.sign("secret", "2", "{}")).isNotEqualTo(original);
        assertThat(HmacUtil.sign("secret", "1", "{ }")).isNotEqualTo(original);
    }
}
