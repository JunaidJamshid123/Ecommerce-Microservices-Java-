package com.shopsphere.notification.messaging;

import com.shopsphere.notification.config.RabbitTopology;
import com.shopsphere.notification.entity.Notification;
import com.shopsphere.notification.enums.NotificationStatus;
import com.shopsphere.notification.repository.NotificationRepository;
import com.shopsphere.notification.support.ApiTestSupport;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.amqp.core.Message;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/** Events arriving over RabbitMQ: email sent once, retried on failure, dead-lettered when hopeless, skipped when nothing to send. */
class NotificationFlowTests extends ApiTestSupport {

    private static final Duration WAIT = Duration.ofSeconds(15);
    private static final String ORDER_DATA = """
            {"orderId":"%s","orderNumber":"SS-20261224-ABC123","status":"PENDING","totalAmount":59.98,"currency":"USD","itemCount":2,
             "items":[{"productId":"p1","productName":"Mug","quantity":2,"unitPrice":29.99,"lineTotal":59.98}]}"""
            .formatted(UUID.randomUUID());

    @Autowired
    private NotificationRepository notificationRepository;

    @Test
    void orderPlacedSendsEmailAndRecordsIt() {
        UUID eventId = publish("OrderPlaced", "order.placed", "user-1", "user-1@example.com", ORDER_DATA);

        Notification sent = awaitStatus(eventId, NotificationStatus.SENT);
        assertThat(sent.getRecipient()).isEqualTo("user-1@example.com");
        assertThat(sent.getSubject()).isEqualTo("We received your order SS-20261224-ABC123");
        assertThat(sent.getBody()).contains("2 x Mug").contains("Total: 59.98 USD");
        assertThat(sent.getAttempts()).isEqualTo(1);
        assertThat(sent.getSentAt()).isNotNull();

        ArgumentCaptor<SimpleMailMessage> mail = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(mail.capture());
        assertThat(mail.getValue().getTo()).containsExactly("user-1@example.com");
        assertThat(mail.getValue().getFrom()).contains("no-reply@shopsphere.local");
    }

    @Test
    void duplicateEventIsEmailedOnce() {
        String json = """
                {"eventId":"%s","eventType":"UserRegistered","source":"user-service","userId":"u2","email":"u2@example.com",
                 "data":{"firstName":"Ada","lastName":"Lovelace"}}""".formatted(UUID.randomUUID());
        publishRaw("user.registered", json, "dup");
        publishRaw("user.registered", json, "dup");

        await().atMost(WAIT).until(() -> notificationRepository.count() == 1);
        await().during(Duration.ofSeconds(2)).atMost(WAIT).untilAsserted(() -> verify(mailSender, times(1)).send(any(SimpleMailMessage.class)));
        assertThat(notificationRepository.findAll().getFirst().getSubject()).isEqualTo("Welcome to ShopSphere, Ada!");
    }

    @Test
    void transientMailFailureIsRetriedUntilSent() {
        doThrow(new MailSendException("SMTP down"))
                .doThrow(new MailSendException("SMTP down"))
                .doNothing()
                .when(mailSender).send(any(SimpleMailMessage.class));

        UUID eventId = publish("PaymentSucceeded", "payment.succeeded", "user-3", "user-3@example.com",
                "{\"orderNumber\":\"SS-1\",\"amount\":10.00,\"currency\":\"USD\",\"cardBrand\":\"VISA\",\"cardLast4\":\"4242\"}");

        Notification sent = awaitStatus(eventId, NotificationStatus.SENT);
        assertThat(sent.getAttempts()).isEqualTo(3);
        verify(mailSender, times(3)).send(any(SimpleMailMessage.class));
        assertThat(rabbitTemplate.receive(RabbitTopology.DEAD_LETTER_QUEUE)).isNull();
    }

    @Test
    void permanentFailureEndsInDeadLetterQueueAndFailedRow() {
        doThrow(new MailSendException("Mailbox unavailable")).when(mailSender).send(any(SimpleMailMessage.class));

        UUID eventId = publish("OrderShipped", "order.shipped", "user-4", "user-4@example.com",
                "{\"orderNumber\":\"SS-2\",\"totalAmount\":5,\"currency\":\"USD\"}");

        Notification failed = awaitStatus(eventId, NotificationStatus.FAILED);
        assertThat(failed.getAttempts()).isEqualTo(3);
        assertThat(failed.getError()).contains("Mailbox unavailable");

        Message dead = rabbitTemplate.receive(RabbitTopology.DEAD_LETTER_QUEUE, 5000);
        assertThat(dead).isNotNull();
        assertThat((String) dead.getMessageProperties().getHeader(NotificationListener.FAILURE_HEADER)).contains("Mailbox unavailable");
        doNothing().when(mailSender).send(any(SimpleMailMessage.class));
    }

    @Test
    void unreadableMessageGoesStraightToDeadLetterQueue() {
        publishRaw("order.placed", "this is not json", "poison");

        Message dead = rabbitTemplate.receive(RabbitTopology.DEAD_LETTER_QUEUE, 10000);
        assertThat(dead).isNotNull();
        assertThat(new String(dead.getBody())).isEqualTo("this is not json");
        assertThat((String) dead.getMessageProperties().getHeader(NotificationListener.FAILURE_HEADER)).startsWith("Unreadable event");
        assertThat(notificationRepository.count()).isZero();
        verify(mailSender, never()).send(any(SimpleMailMessage.class));
    }

    @Test
    void eventsWithoutRecipientOrTemplateAreSkipped() {
        UUID noEmail = publish("OrderDelivered", "order.delivered", "user-5", null, "{\"orderNumber\":\"SS-3\"}");
        UUID unknown = publish("OrderAudited", "order.audited", "user-5", "user-5@example.com", "{}");

        assertThat(awaitStatus(noEmail, NotificationStatus.SKIPPED).getError()).isEqualTo("No recipient address");
        assertThat(awaitStatus(unknown, NotificationStatus.SKIPPED).getError()).isEqualTo("No email template for OrderAudited");
        verify(mailSender, never()).send(any(SimpleMailMessage.class));
    }

    private Notification awaitStatus(UUID eventId, NotificationStatus status) {
        await().atMost(WAIT).until(() -> notificationRepository.findByEventId(eventId)
                .map(n -> n.getStatus() == status).orElse(false));
        return notificationRepository.findByEventId(eventId).orElseThrow();
    }
}
