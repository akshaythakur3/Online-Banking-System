package com.bank.ledger.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record TransferEvent(UUID eventId, UUID transferId, UUID sourceAccountId,
                            UUID destinationAccountId, BigDecimal amount, String currency,
                            Instant occurredAt) {
}
