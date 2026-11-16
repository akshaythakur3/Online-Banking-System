package com.bank.ledger.dto;

import com.bank.ledger.model.Transfer;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record TransferResponse(UUID id, UUID sourceAccountId, UUID destinationAccountId,
                               BigDecimal amount, String currency, String description,
                               String status, Instant createdAt) {

    public static TransferResponse from(Transfer transfer) {
        return new TransferResponse(transfer.getId(), transfer.getSourceAccountId(),
                transfer.getDestinationAccountId(), transfer.getAmount(), transfer.getCurrency(),
                transfer.getDescription(), "COMPLETED", transfer.getCreatedAt());
    }
}
