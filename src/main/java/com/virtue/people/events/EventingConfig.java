package com.virtue.people.events;

import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration
@EnableScheduling
public class EventingConfig {

    @Bean
    public TopicExchange peopleExchange() {
        return new TopicExchange(OutboxRelay.EXCHANGE, true, false);
    }

    @Bean
    public TopicExchange notificationExchange() {
        return new TopicExchange(OutboxRelay.NOTIFICATION_EXCHANGE, true, false);
    }

    @Bean
    public Declarables enrollmentTopology() {
        String queue = EnrollmentCompletedConsumer.QUEUE;
        TopicExchange billing = new TopicExchange("virtue.billing", true, false);
        DirectExchange dead = new DirectExchange("people.dlx", true, false);
        Queue enrollments = QueueBuilder.durable(queue).deadLetterExchange(dead.getName())
                .deadLetterRoutingKey(queue).build();
        Queue unread = QueueBuilder.durable(queue + ".dlq").build();
        return new Declarables(billing, dead, enrollments, unread,
                BindingBuilder.bind(enrollments).to(billing).with("billing.enrollment.completed"),
                BindingBuilder.bind(unread).to(dead).with(queue));
    }
}
