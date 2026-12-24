package com.shopsphere.payment.service;

import com.shopsphere.payment.dto.request.CardDetails;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Map;

/**
 * Simulated card processor, standing in for a real provider (e.g. Stripe test mode).
 * 4000000000000002 is declined, 4000000000009995 has insufficient funds; any other valid card succeeds.
 */
@Component
public class FakePaymentProvider {

    private static final Map<String, String> DECLINES = Map.of(
            "4000000000000002", "Card declined",
            "4000000000009995", "Insufficient funds");
    private static final SecureRandom RANDOM = new SecureRandom();

    public record ChargeResult(boolean succeeded, String reference, String failureReason) {
    }

    public ChargeResult charge(CardDetails card, BigDecimal amount, String currency) {
        String decline = DECLINES.get(card.number());
        if (decline != null) {
            return new ChargeResult(false, null, decline);
        }
        return new ChargeResult(true, reference("ch_"), null);
    }

    public String refund(String chargeReference) {
        return reference("re_");
    }

    public static String brandOf(String number) {
        return switch (number.charAt(0)) {
            case '4' -> "VISA";
            case '5' -> "MASTERCARD";
            case '3' -> "AMEX";
            default -> "CARD";
        };
    }

    private static String reference(String prefix) {
        byte[] bytes = new byte[12];
        RANDOM.nextBytes(bytes);
        return prefix + HexFormat.of().formatHex(bytes);
    }
}
