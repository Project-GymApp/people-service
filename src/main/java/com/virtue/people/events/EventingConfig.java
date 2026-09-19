package com.virtue.people.events;

import org.springframework.amqp.core.TopicExchange;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Consumers declare their own queues and bindings; this service does not know who listens.
 Auth binds to people.staff.deactivated (001 FR-221b); Audit binds to all seven. */
@Configuration
@EnableScheduling
public class EventingConfig {

    @Bean
    public TopicExchange peopleExchange() {
        return new TopicExchange(OutboxRelay.EXCHANGE, true, false);
    }
}
