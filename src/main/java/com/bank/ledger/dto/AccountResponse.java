package com.bank.ledger.dto;

import com.bank.ledger.model.Account;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record AccountResponse(UUID id, String ownerReference, String name, String currency,
                              BigDecimal balance, long version, Instant createdAt) {

    public static AccountResponse from(Account account) {
        return new AccountResponse(account.getId(), account.getOwnerReference(), account.getName(),
                account.getCurrency(), account.getBalance(), account.getVersion(), account.getCreatedAt());
    }
}
