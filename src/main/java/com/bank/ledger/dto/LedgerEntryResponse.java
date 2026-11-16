package com.bank.ledger.dto;

import com.bank.ledger.model.EntryDirection;
import com.bank.ledger.model.LedgerEntry;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record LedgerEntryResponse(UUID id, UUID transferId, UUID accountId, EntryDirection direction,
                                 BigDecimal amount, String currency, Instant createdAt) {

    public static LedgerEntryResponse from(LedgerEntry entry) {
        return new LedgerEntryResponse(entry.getId(), entry.getTransferId(), entry.getAccountId(),
                entry.getDirection(), entry.getAmount(), entry.getCurrency(), entry.getCreatedAt());
    }
}
