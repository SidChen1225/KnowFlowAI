package com.knowflow.document.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.knowflow.common.config.KnowFlowProperties;
import com.knowflow.document.messaging.DocumentTaskExchange;
import com.knowflow.document.messaging.DocumentTaskQueue;
import com.knowflow.document.messaging.DocumentTaskRoutingKey;
import org.springframework.amqp.core.AcknowledgeMode;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.rabbit.annotation.EnableRabbit;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.DefaultJackson2JavaTypeMapper;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableRabbit
@ConditionalOnProperty(
        name = "knowflow.processing.transport",
        havingValue = "rabbit",
        matchIfMissing = true
)
public class RabbitDocumentConfig {

    @Bean
    public Declarables documentTaskDeclarables() {
        DirectExchange exchange = new DirectExchange(
                DocumentTaskExchange.NAME, true, false
        );
        DirectExchange deadLetterExchange = new DirectExchange(
                "knowflow.document.dlx", true, false
        );
        Queue processQueue = QueueBuilder.durable(DocumentTaskQueue.PROCESS)
                .deadLetterExchange("knowflow.document.dlx")
                .deadLetterRoutingKey(DocumentTaskRoutingKey.DEAD)
                .build();
        Queue deadLetterQueue = QueueBuilder.durable(DocumentTaskQueue.DEAD).build();

        Binding processBinding = BindingBuilder.bind(processQueue)
                .to(exchange)
                .with(DocumentTaskRoutingKey.PROCESS);
        Binding deadLetterBinding = BindingBuilder.bind(deadLetterQueue)
                .to(deadLetterExchange)
                .with(DocumentTaskRoutingKey.DEAD);
        return new Declarables(
                exchange,
                deadLetterExchange,
                processQueue,
                deadLetterQueue,
                processBinding,
                deadLetterBinding
        );
    }

    @Bean
    public MessageConverter documentTaskMessageConverter(ObjectMapper objectMapper) {
        Jackson2JsonMessageConverter converter =
                new Jackson2JsonMessageConverter(objectMapper);
        DefaultJackson2JavaTypeMapper typeMapper = new DefaultJackson2JavaTypeMapper();
        typeMapper.setTrustedPackages("com.knowflow.document.messaging");
        converter.setJavaTypeMapper(typeMapper);
        return converter;
    }

    @Bean
    public RabbitTemplate rabbitTemplate(
            ConnectionFactory connectionFactory,
            MessageConverter documentTaskMessageConverter
    ) {
        RabbitTemplate template = new RabbitTemplate(connectionFactory);
        template.setMessageConverter(documentTaskMessageConverter);
        template.setMandatory(true);
        return template;
    }

    @Bean
    public RabbitAdmin rabbitAdmin(ConnectionFactory connectionFactory) {
        RabbitAdmin admin = new RabbitAdmin(connectionFactory);
        admin.setIgnoreDeclarationExceptions(true);
        return admin;
    }

    @Bean
    public SimpleRabbitListenerContainerFactory documentTaskListenerContainerFactory(
            ConnectionFactory connectionFactory,
            MessageConverter documentTaskMessageConverter,
            KnowFlowProperties properties
    ) {
        KnowFlowProperties.Rabbit rabbit = properties.getProcessing().getRabbit();
        SimpleRabbitListenerContainerFactory factory =
                new SimpleRabbitListenerContainerFactory();
        factory.setConnectionFactory(connectionFactory);
        factory.setMessageConverter(documentTaskMessageConverter);
        factory.setAcknowledgeMode(AcknowledgeMode.MANUAL);
        int concurrency = Math.max(1, rabbit.getConcurrency());
        factory.setPrefetchCount(Math.max(1, rabbit.getPrefetch()));
        factory.setConcurrentConsumers(concurrency);
        factory.setMaxConcurrentConsumers(
                Math.max(concurrency, rabbit.getMaxConcurrency())
        );
        factory.setDefaultRequeueRejected(false);
        factory.setMissingQueuesFatal(false);
        return factory;
    }
}
