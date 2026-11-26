package com.ecommerce.cart.repository;

import com.ecommerce.cart.domain.Cart;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Repository;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

@Repository
public class RedisCartRepository implements CartRepository {

    private final RedisTemplate<String, Object> redisTemplate;

    public RedisCartRepository(RedisTemplate<String, Object> redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    private String getKey(UUID buyerId) {
        return "cart:" + buyerId;
    }

    @Override
    public Optional<Cart> findByBuyerId(UUID buyerId) {
        Object obj = redisTemplate.opsForValue().get(getKey(buyerId));
        if (obj instanceof Cart cart) {
            return Optional.of(cart);
        }
        return Optional.empty();
    }

    @Override
    public void save(Cart cart, Duration ttl) {
        redisTemplate.opsForValue().set(getKey(cart.getBuyerId()), cart, ttl);
    }

    @Override
    public void deleteByBuyerId(UUID buyerId) {
        redisTemplate.delete(getKey(buyerId));
    }
}
