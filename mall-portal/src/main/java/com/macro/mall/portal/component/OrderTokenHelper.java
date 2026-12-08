package com.macro.mall.portal.component;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * @author Adan
 * @date 2026/12/06 20:38
 **/
@Component
public class OrderTokenHelper {
    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @Autowired
    private DefaultRedisScript<Long> idempotentCheckAndDelScript;

    @Value("${redis.database}")
    private String REDIS_DATABASE;      // "mall"

    @Value("${redis.key.orderToken}")
    private String REDIS_KEY_ORDER_TOKEN;     // "oms:orderToken"

    @Value("${redis.expire.orderToken}")
    private Long REDIS_EXPIRE_ORDER_TOKEN;     // 300

    private String keyOf(Long memberId, String token) {
        return REDIS_DATABASE + ":" + REDIS_KEY_ORDER_TOKEN + ":" + memberId + ":" + token;
    }

    public String generate(Long memberId) {
        String token = UUID.randomUUID().toString().replace("-", "");
        stringRedisTemplate.opsForValue().
                set(keyOf(memberId, token), "1", REDIS_EXPIRE_ORDER_TOKEN, TimeUnit.SECONDS);
        return token;
    }

    public Boolean consume(Long memberId, String token) {
        String key = keyOf(memberId, token);
        Long result = stringRedisTemplate.execute(
                idempotentCheckAndDelScript,
                Collections.singletonList(key)
        );
        return result == 1L;
    }
}