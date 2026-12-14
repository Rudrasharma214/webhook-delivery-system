package com.webhookdelivery.service;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/**
 * Per-IP rate limiting backed by Redis counters. Fails open: if Redis is unreachable the request is let through.
 */
@Service
public class RateLimitService {

    private static final Logger log = LoggerFactory.getLogger(RateLimitService.class);

    /** What an IP is blocked from. LOGIN = tenant-authenticated endpoints, ADMIN = /admin, REGISTER = POST /tenants. */
    public enum Scope {
        LOGIN,
        ADMIN,
        REGISTER
    }

    private record Rule(int limit, Duration window) {}

    private final StringRedisTemplate redisTemplate;
    private final int ipPerSecond;
    private final Duration blockDuration;
    private final Map<Scope, Rule> rules;

    public RateLimitService(
            StringRedisTemplate redisTemplate,
            @Value("${webhook.rate-limit.ip-per-second}") int ipPerSecond,
            @Value("${webhook.rate-limit.block-seconds}") long blockSeconds,
            @Value("${webhook.rate-limit.login-failures}") int loginFailures,
            @Value("${webhook.rate-limit.login-failure-window-seconds}") long loginWindowSeconds,
            @Value("${webhook.rate-limit.admin-failures}") int adminFailures,
            @Value("${webhook.rate-limit.admin-failure-window-seconds}") long adminWindowSeconds,
            @Value("${webhook.rate-limit.register-limit}") int registerLimit,
            @Value("${webhook.rate-limit.register-window-seconds}") long registerWindowSeconds) {
        this.redisTemplate = redisTemplate;
        this.ipPerSecond = ipPerSecond;
        this.blockDuration = Duration.ofSeconds(blockSeconds);
        this.rules = Map.of(
                Scope.LOGIN, new Rule(loginFailures, Duration.ofSeconds(loginWindowSeconds)),
                Scope.ADMIN, new Rule(adminFailures, Duration.ofSeconds(adminWindowSeconds)),
                Scope.REGISTER, new Rule(registerLimit, Duration.ofSeconds(registerWindowSeconds)));
    }

    /** Seconds left on the IP's block for this scope; 0 when it is not blocked. */
    public long blockedSeconds(Scope scope, String ip) {
        return failOpen(
                () -> {
                    Long ttl = redisTemplate.getExpire(blockKey(scope, ip), TimeUnit.SECONDS);
                    return ttl == null ? 0L : Math.max(ttl, 0L);
                },
                0L);
    }

    /** Counts one request from the IP and tells whether it went over the per-second limit. */
    public boolean ipWallExceeded(String ip) {
        return failOpen(() -> count("wall", ip, Duration.ofSeconds(1)) > ipPerSecond, false);
    }

    /** Counts one hit for the scope's rule. Once the limit is passed the IP is blocked and true is returned. */
    public boolean hit(Scope scope, String ip) {
        Rule rule = rules.get(scope);
        return failOpen(
                () -> {
                    if (count(scope.name(), ip, rule.window()) <= rule.limit()) {
                        return false;
                    }
                    redisTemplate.opsForValue().set(blockKey(scope, ip), "1", blockDuration);
                    return true;
                },
                false);
    }

    private long count(String name, String ip, Duration window) {
        String key = "ratelimit:" + name + ":" + ip + ":" + System.currentTimeMillis() / window.toMillis();
        long count = redisTemplate.opsForValue().increment(key);
        if (count == 1) {
            redisTemplate.expire(key, window);
        }
        return count;
    }

    private static String blockKey(Scope scope, String ip) {
        return "ratelimit:block:" + scope.name() + ":" + ip;
    }

    private static <T> T failOpen(Supplier<T> action, T fallback) {
        try {
            return action.get();
        } catch (DataAccessException e) {
            log.warn("Rate limiting skipped, Redis unavailable: {}", e.getMessage());
            return fallback;
        }
    }
}
