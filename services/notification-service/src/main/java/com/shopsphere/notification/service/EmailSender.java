package com.shopsphere.notification.service;

import com.shopsphere.notification.config.NotificationProperties;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

/** Sends a plain-text email over SMTP, wrapped in an observation so it shows up as a span in the event's trace. */
@Component
@RequiredArgsConstructor
public class EmailSender {

    private final JavaMailSender mailSender;
    private final NotificationProperties properties;
    private final ObservationRegistry observationRegistry;

    public void send(String to, String subject, String body, String eventType) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(properties.mailFrom());
        message.setTo(to);
        message.setSubject(subject);
        message.setText(body);
        Observation.createNotStarted("notification.email", observationRegistry)
                .contextualName("send email " + eventType)
                .lowCardinalityKeyValue("event.type", eventType)
                .observe(() -> mailSender.send(message));
    }
}
