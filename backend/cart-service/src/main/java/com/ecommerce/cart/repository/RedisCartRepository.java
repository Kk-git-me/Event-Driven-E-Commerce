package com.ecommerce.cart.repository;

import com.ecommerce.cart.domain.Cart;
import com.ecommerce.observability.ObservabilityMdc;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Repository;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Repository
public class RedisCartRepository implements CartRepository {

    private static final Logger log = LoggerFactory.getLogger(RedisCartRepository.class);
    private final RedisTemplate<String, Object> redisTemplate;

    public RedisCartRepository(RedisTemplate<String, Object> redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    private String getKey(UUID buyerId) {
        return "cart:" + buyerId;
    }

    @Override
    public Optional<Cart> findByBuyerId(UUID buyerId) {
        long start = System.nanoTime();
        String key = getKey(buyerId);
        try {
            Object obj = redisTemplate.opsForValue().get(key);
            if (log.isDebugEnabled()) {
                try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withFields(Map.of(
                        ObservabilityMdc.EVENT_ACTION, "redis.command.executed",
                        ObservabilityMdc.DB_SYSTEM, "redis",
                        ObservabilityMdc.DB_OPERATION, "GET",
                        ObservabilityMdc.DURATION_MS, ObservabilityMdc.formatElapsedMs(start)))) {
                    log.debug("Redis GET cart keyPattern=cart:<uuid> hit={} durationMs={}",
                            obj instanceof Cart, ObservabilityMdc.formatElapsedMs(start));
                }
            }
            if (obj instanceof Cart cart) {
                return Optional.of(cart);
            }
            return Optional.empty();
        } catch (RuntimeException ex) {
            try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withFields(Map.of(
                    ObservabilityMdc.EVENT_ACTION, "redis.command.failed",
                    ObservabilityMdc.DB_SYSTEM, "redis",
                    ObservabilityMdc.DB_OPERATION, "GET",
                    ObservabilityMdc.DURATION_MS, ObservabilityMdc.formatElapsedMs(start)))) {
                log.error("Redis GET failed for buyerId={}", buyerId, ex);
                ObservabilityMdc.markExceptionLogged(ex);
            }
            throw ex;
        }
    }

    @Override
    public void save(Cart cart, Duration ttl) {
        long start = System.nanoTime();
        String key = getKey(cart.getBuyerId());
        try {
            redisTemplate.opsForValue().set(key, cart, ttl);
            if (log.isDebugEnabled()) {
                try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withFields(Map.of(
                        ObservabilityMdc.EVENT_ACTION, "redis.command.executed",
                        ObservabilityMdc.DB_SYSTEM, "redis",
                        ObservabilityMdc.DB_OPERATION, "SETEX",
                        ObservabilityMdc.DURATION_MS, ObservabilityMdc.formatElapsedMs(start)))) {
                    log.debug("Redis SET cart keyPattern=cart:<uuid> ttlSeconds={} durationMs={}",
                            ttl.toSeconds(), ObservabilityMdc.formatElapsedMs(start));
                }
            }
        } catch (RuntimeException ex) {
            try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withFields(Map.of(
                    ObservabilityMdc.EVENT_ACTION, "redis.command.failed",
                    ObservabilityMdc.DB_SYSTEM, "redis",
                    ObservabilityMdc.DB_OPERATION, "SETEX",
                    ObservabilityMdc.DURATION_MS, ObservabilityMdc.formatElapsedMs(start)))) {
                log.error("Redis SET failed for buyerId={}", cart.getBuyerId(), ex);
                ObservabilityMdc.markExceptionLogged(ex);
            }
            throw ex;
        }
    }

    @Override
    public void deleteByBuyerId(UUID buyerId) {
        long start = System.nanoTime();
        String key = getKey(buyerId);
        try {
            redisTemplate.delete(key);
            if (log.isDebugEnabled()) {
                try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withFields(Map.of(
                        ObservabilityMdc.EVENT_ACTION, "redis.command.executed",
                        ObservabilityMdc.DB_SYSTEM, "redis",
                        ObservabilityMdc.DB_OPERATION, "DEL",
                        ObservabilityMdc.DURATION_MS, ObservabilityMdc.formatElapsedMs(start)))) {
                    log.debug("Redis DEL cart keyPattern=cart:<uuid> durationMs={}",
                            ObservabilityMdc.formatElapsedMs(start));
                }
            }
        } catch (RuntimeException ex) {
            try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withFields(Map.of(
                    ObservabilityMdc.EVENT_ACTION, "redis.command.failed",
                    ObservabilityMdc.DB_SYSTEM, "redis",
                    ObservabilityMdc.DB_OPERATION, "DEL",
                    ObservabilityMdc.DURATION_MS, ObservabilityMdc.formatElapsedMs(start)))) {
                log.error("Redis DEL failed for buyerId={}", buyerId, ex);
                ObservabilityMdc.markExceptionLogged(ex);
            }
            throw ex;
        }
    }
}
