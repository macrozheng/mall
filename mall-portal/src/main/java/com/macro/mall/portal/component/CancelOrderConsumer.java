package com.macro.mall.portal.component;

import com.macro.mall.portal.service.OmsPortalOrderService;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 订单超时关单消费者
 * 幂等：Redis 去重 + cancelOrder 内部状态 CAS（双保险）
 */
@Slf4j
@Component
@RocketMQMessageListener(
        topic = "${mq.order.topic}",
        consumerGroup = "${mq.order.consumer-group}"
)
public class CancelOrderConsumer implements RocketMQListener<Long> {

    @Autowired
    private OmsPortalOrderService portalOrderService;

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @Override
    public void onMessage(Long orderId) {
        String key = "mall:oms:cancel:" + orderId;
        // ① 去重：抢不到的说明已处理/正在处理，直接 ACK
        Boolean first = stringRedisTemplate.opsForValue().setIfAbsent(key, "1", Duration.ofDays(1));
        if (Boolean.FALSE.equals(first)) {
            log.info("重复的关单消息，跳过 orderId={}", orderId);
            return;
        }
        try {
            // ② 真正关单：内部 CAS（WHERE status=0），已支付会自动跳过
            portalOrderService.cancelOrder(orderId);
            log.info("订单超时关闭完成 orderId={}", orderId);
        } catch (Exception e) {
            // ③ 失败必须删 key，否则重试永远被挡
            stringRedisTemplate.delete(key);
            log.error("关单失败，将重试 orderId={}", orderId, e);
            throw e;      // 抛出去 -> broker 触发 RECONSUME_LATER
        }
    }
}