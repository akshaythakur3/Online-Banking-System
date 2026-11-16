package com.bank.ledger.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.bank.ledger.dto.TransferEvent;
import com.bank.ledger.dto.TransferRequest;
import com.bank.ledger.dto.TransferResponse;
import com.bank.ledger.model.Account;
import com.bank.ledger.model.EntryDirection;
import com.bank.ledger.model.IdempotencyRecord;
import com.bank.ledger.model.LedgerEntry;
import com.bank.ledger.model.OutboxEvent;
import com.bank.ledger.model.Transfer;
import com.bank.ledger.repository.AccountRepository;
import com.bank.ledger.repository.IdempotencyRecordRepository;
import com.bank.ledger.repository.LedgerEntryRepository;
import com.bank.ledger.repository.OutboxEventRepository;
import com.bank.ledger.repository.TransferRepository;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class TransferService {

    public static final UUID CLEARING_ACCOUNT_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");

    private final AccountRepository accountRepository;
    private final TransferRepository transferRepository;
    private final LedgerEntryRepository ledgerEntryRepository;
    private final IdempotencyRecordRepository idempotencyRepository;
    private final OutboxEventRepository outboxRepository;
    private final ObjectMapper objectMapper;
    private final MeterRegistry meterRegistry;
    private final String eventsTopic;

    public TransferService(AccountRepository accountRepository, TransferRepository transferRepository,
                           LedgerEntryRepository ledgerEntryRepository,
                           IdempotencyRecordRepository idempotencyRepository,
                           OutboxEventRepository outboxRepository, ObjectMapper objectMapper,
                           MeterRegistry meterRegistry,
                           @Value("${ledger.kafka.transfer-events-topic}") String eventsTopic) {
        this.accountRepository = accountRepository;
        this.transferRepository = transferRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.idempotencyRepository = idempotencyRepository;
        this.outboxRepository = outboxRepository;
        this.objectMapper = objectMapper;
        this.meterRegistry = meterRegistry;
        this.eventsTopic = eventsTopic;
    }

    @Transactional
    public TransferResponse transfer(String idempotencyKey, TransferRequest request) {
        Transfer transfer = execute(idempotencyKey, request.sourceAccountId(),
                request.destinationAccountId(), request.amount(), request.description(), false);
        return TransferResponse.from(transfer);
    }

    @Transactional
    public Transfer fundOpeningBalance(Account destination, BigDecimal amount) {
        return execute("account-opening:" + destination.getId(),
                CLEARING_ACCOUNT_ID, destination.getId(), amount, "Initial funding", true);
    }

    @Transactional(readOnly = true)
    public TransferResponse getTransfer(UUID id) {
        Transfer transfer = transferRepository.findById(id)
                .orElseThrow(() -> new AccountNotFoundException("Transfer not found"));
        return TransferResponse.from(transfer);
    }

    private Transfer execute(String idempotencyKey, UUID sourceId, UUID destinationId,
                             BigDecimal requestedAmount, String description, boolean allowSystemDebit) {
        String key = normalizeKey(idempotencyKey);
        BigDecimal amount = requestedAmount.setScale(2, RoundingMode.UNNECESSARY);
        String requestHash = hashRequest(sourceId, destinationId, amount, description);

        idempotencyRepository.claimIfAbsent(key);
        IdempotencyRecord idempotency = idempotencyRepository.findByIdForUpdate(key)
                .orElseThrow(() -> new IllegalStateException("Could not claim idempotency key"));
        if (idempotency.getTransferId() != null) {
            if (!requestHash.equals(idempotency.getRequestHash())) {
                throw new IdempotencyConflictException();
            }
            return transferRepository.findById(idempotency.getTransferId())
                    .orElseThrow(() -> new IllegalStateException("Idempotency record references a missing transfer"));
        }

        List<UUID> accountIds = List.of(sourceId, destinationId).stream().sorted().toList();
        Map<UUID, Account> accounts = accountRepository.findAllByIdForUpdate(accountIds).stream()
                .collect(Collectors.toMap(Account::getId, Function.identity()));
        Account source = accounts.get(sourceId);
        Account destination = accounts.get(destinationId);
        if (source == null || destination == null) {
            throw new AccountNotFoundException("Source or destination account not found");
        }
        if (sourceId.equals(destinationId)) {
            throw new IllegalArgumentException("Source and destination accounts must be different");
        }
        if (destination.isSystemAccount() || (source.isSystemAccount() && !allowSystemDebit)) {
            throw new IllegalArgumentException("Transfers to or from system accounts are not allowed");
        }
        if (!source.getCurrency().equals(destination.getCurrency())) {
            throw new IllegalArgumentException("Accounts must use the same currency");
        }
        if (!source.isSystemAccount() && source.getBalance().compareTo(amount) < 0) {
            throw new InsufficientFundsException();
        }

        UUID transferId = UUID.randomUUID();
        Instant now = Instant.now();
        Transfer transfer = new Transfer(transferId, sourceId, destinationId, amount,
                source.getCurrency(), description);
        source.setBalance(source.getBalance().subtract(amount));
        destination.setBalance(destination.getBalance().add(amount));

        LedgerEntry debit = new LedgerEntry(UUID.randomUUID(), transferId, sourceId,
                EntryDirection.DEBIT, amount, source.getCurrency());
        LedgerEntry credit = new LedgerEntry(UUID.randomUUID(), transferId, destinationId,
                EntryDirection.CREDIT, amount, source.getCurrency());

        TransferEvent event = new TransferEvent(UUID.randomUUID(), transferId, sourceId,
                destinationId, amount, source.getCurrency(), now);
        transferRepository.save(transfer);
        accountRepository.saveAll(List.of(source, destination));
        ledgerEntryRepository.saveAll(List.of(debit, credit));
        outboxRepository.save(new OutboxEvent(event.eventId(), transferId,
                "transfer.completed", serialize(event)));
        idempotency.setRequestHash(requestHash);
        idempotency.setTransferId(transferId);
        idempotencyRepository.save(idempotency);
        meterRegistry.counter("ledger.transfers.completed").increment();
        meterRegistry.counter("ledger.transfer.amount", "currency", source.getCurrency()).increment(amount.doubleValue());
        return transfer;
    }

    private String normalizeKey(String key) {
        if (key == null || key.isBlank() || key.length() > 128) {
            throw new IllegalArgumentException("Idempotency-Key must contain 1 to 128 characters");
        }
        return key.trim();
    }

    private String hashRequest(UUID sourceId, UUID destinationId, BigDecimal amount, String description) {
        String canonical = sourceId + "|" + destinationId + "|" + amount.toPlainString() + "|"
                + (description == null ? "" : description.trim());
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
    }

    private String serialize(TransferEvent event) {
        try {
            return objectMapper.writeValueAsString(event);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialize transfer event", e);
        }
    }
}
