package com.shopsphere.notification.service;

import com.shopsphere.notification.messaging.EventEnvelope;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Plain-text email templates, one per event type; unknown types get none (the notification is SKIPPED). */
@Component
public class EmailComposer {

    public record Email(String subject, String body) {
    }

    public Optional<Email> compose(EventEnvelope event) {
        String order = event.text("orderNumber");
        String amount = event.text("amount").isEmpty() ? money(event, "totalAmount") : money(event, "amount");
        return Optional.ofNullable(switch (event.eventType()) {
            case "UserRegistered" -> new Email("Welcome to ShopSphere, " + event.text("firstName") + "!",
                    "Hi " + event.text("firstName") + ",\n\nYour ShopSphere account is ready. Happy shopping!");
            case "OrderPlaced" -> new Email("We received your order " + order,
                    "Thanks for your order " + order + ".\n\n" + items(event) + "\nTotal: " + amount
                            + "\n\nPlease complete the payment soon; unpaid orders are cancelled automatically.");
            case "OrderCancelled" -> new Email("Your order " + order + " was cancelled",
                    "Your order " + order + " (" + amount + ") was cancelled." + note(event)
                            + "\nAny reserved items are available again.");
            case "OrderExpired" -> new Email("Your order " + order + " expired",
                    "We didn't receive the payment for order " + order + " (" + amount + ") in time, so it was cancelled.");
            case "OrderShipped" -> new Email("Your order " + order + " is on its way",
                    "Good news: order " + order + " has shipped." + note(event));
            case "OrderDelivered" -> new Email("Your order " + order + " was delivered",
                    "Order " + order + " was delivered. Enjoy!" + note(event));
            case "PaymentSucceeded" -> new Email("Payment received for order " + order,
                    "We received " + amount + " for order " + order + " (" + event.text("cardBrand") + " ending in "
                            + event.text("cardLast4") + "). Your order is confirmed.");
            case "PaymentFailed" -> new Email("Payment failed for order " + order,
                    "Your payment of " + amount + " for order " + order + " failed: " + event.text("failureReason")
                            + ".\nYou can try again with another card before the order expires.");
            case "PaymentRefunded" -> new Email("Refund issued for order " + order,
                    "We refunded " + amount + " for order " + order + " to your " + event.text("cardBrand") + " card ending in "
                            + event.text("cardLast4") + "." + (event.text("refundReason").isEmpty() ? "" : "\nReason: " + event.text("refundReason")));
            default -> null;
        });
    }

    private static String money(EventEnvelope event, String key) {
        return event.text(key) + " " + event.text("currency");
    }

    private static String note(EventEnvelope event) {
        String note = event.text("note");
        return note.isBlank() ? "" : "\nNote: " + note;
    }

    private static String items(EventEnvelope event) {
        if (!(event.data().get("items") instanceof List<?> items)) {
            return "";
        }
        StringBuilder text = new StringBuilder();
        for (Object entry : items) {
            if (entry instanceof Map<?, ?> item) {
                text.append("- ").append(item.get("quantity")).append(" x ").append(item.get("productName"))
                        .append(" @ ").append(item.get("unitPrice")).append(" = ").append(item.get("lineTotal")).append('\n');
            }
        }
        return text.toString();
    }
}
