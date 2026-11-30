package com.oriole.wisepen.system.config;

import com.oriole.wisepen.system.service.event.ClientEventConnectionRegistry;
import com.oriole.wisepen.system.service.event.ClientEventRedisBus;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

import java.nio.charset.StandardCharsets;

@Configuration
public class ClientEventRedisConfiguration {

    @Bean
    public RedisMessageListenerContainer clientEventRedisMessageListenerContainer(
            RedisConnectionFactory connectionFactory,
            ClientEventRedisBus redisBus,
            ClientEventConnectionRegistry registry
    ) {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connectionFactory);
        container.addMessageListener(
                (message, pattern) -> redisBus.handleMessage(
                        new String(message.getBody(), StandardCharsets.UTF_8), registry), new ChannelTopic(ClientEventRedisBus.CHANNEL));
        return container;
    }
}
