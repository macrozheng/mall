package com.macro.mall.portal.component;


import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.apache.rocketmq.spring.support.RocketMQHeaders;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.messaging.Message;
import org.springframework.messaging.support.MessageBuilder;

/**
 * 取消订单消息的发送者
 * Created by macro on 2018/9/14.
 */
@Component
public class CancelOrderSender {
    private static final Logger LOGGER = LoggerFactory.getLogger(CancelOrderSender.class);
    @Autowired
    private RocketMQTemplate rocketMQTemplate;

    @Value("${mq.order.topic}")
    private String topic;

    @Value("${mq.order.delay-level}")
    private Integer delayLevel;

    /**
     *
     * @param orderId      订单id（也是消息 keys，便于 dashboard 检索）
     * @param delayTimes   保留参数（RocketMQ 4.x 只能用固定级别，按 delay-level 走）
     *      */
    public void sendMessage(Long orderId,final long delayTimes){
        Message<Long> message = MessageBuilder.withPayload(orderId)
                .setHeader(RocketMQHeaders.KEYS, String.valueOf(orderId))
                .build();
        rocketMQTemplate.syncSend(topic, message, 3000, delayLevel);
    }
}
