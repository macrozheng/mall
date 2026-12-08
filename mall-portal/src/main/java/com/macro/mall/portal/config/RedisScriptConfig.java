package com.macro.mall.portal.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.script.DefaultRedisScript;

/**
 * @author Adan
 * @date 2026/12/06 21:17
 **/
@Configuration
public class RedisScriptConfig {

    @Bean
    public DefaultRedisScript<Long> idempotentCheckAndDelScript() {
        DefaultRedisScript<Long> script = new DefaultRedisScript<>();
        script.setLocation(new ClassPathResource("lua/idempotent_check_and_del.lua"));
        script.setResultType(Long.class);
        return script;
    }
}