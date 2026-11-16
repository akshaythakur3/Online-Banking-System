package com.bank.ledger.service;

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
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TransferServiceTest {

    @Mock private AccountRepository accountRepository;
    @Mock private TransferRepository transferRepository;
    @Mock private LedgerEntryRepository ledgerEntryRepository;
    @Mock private IdempotencyRecordRepository idempotencyRepository;
    @Mock private OutboxEventRepository outboxRepository;

    private TransferService transferService;
    private Account source;
    private Account destination;
    private final Map<String, IdempotencyRecord> idempotencyRecords = new HashMap<>();
    private final Map<UUID, Transfer> transfers = new HashMap<>();
    private final List<LedgerEntry> entries = new ArrayList<>();

    @BeforeEach
    void setUp() {
        UUID sourceId = UUID.randomUUID();
        UUID destinationId = UUID.randomUUID();
        source = new Account(sourceId, "source-owner", "Source", "USD", false);
        source.setBalance(new BigDecimal("100.00"));
        destination = new Account(destinationId, "destination-owner", "Destination", "USD", false);

        when(idempotencyRepository.claimIfAbsent(anyString())).thenAnswer(invocation -> {
            idempotencyRecords.computeIfAbsent(invocation.getArgument(0), IdempotencyRecord::new);
            return 1;
        });
        when(idempotencyRepository.findByIdForUpdate(anyString()))
                .thenAnswer(invocation -> Optional.ofNullable(idempotencyRecords.get(invocation.getArgument(0))));
        when(idempotencyRepository.save(any(IdempotencyRecord.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(accountRepository.findAllByIdForUpdate(anyList()))
                .thenAnswer(invocation -> List.of(source, destination));
        when(transferRepository.save(any(Transfer.class))).thenAnswer(invocation -> {
            Transfer transfer = invocation.getArgument(0);
            transfers.put(transfer.getId(), transfer);
            return transfer;
        });
        when(ledgerEntryRepository.saveAll(anyList())).thenAnswer(invocation -> {
            entries.addAll(invocation.getArgument(0));
            return invocation.getArgument(0);
        });
        when(outboxRepository.save(any(OutboxEvent.class))).thenAnswer(invocation -> invocation.getArgument(0));

        transferService = new TransferService(accountRepository, transferRepository, ledgerEntryRepository,
                idempotencyRepository, outboxRepository, new ObjectMapper().findAndRegisterModules(),
                new SimpleMeterRegistry(),
                "payments.transfer-events");
    }

    @Test
    void transferWritesBalancedEntriesAndReplaysSameIdempotentResponse() {
        when(transferRepository.findById(any(UUID.class)))
                .thenAnswer(invocation -> Optional.ofNullable(transfers.get(invocation.getArgument(0))));
        TransferRequest request = new TransferRequest(source.getId(), destination.getId(),
                new BigDecimal("25.00"), "invoice 42");

        TransferResponse original = transferService.transfer("payment-42", request);
        TransferResponse replay = transferService.transfer("payment-42", request);

        assertEquals(original.id(), replay.id());
        assertEquals(new BigDecimal("75.00"), source.getBalance());
        assertEquals(new BigDecimal("25.00"), destination.getBalance());
        assertEquals(2, entries.size());
        assertEquals(1, entries.stream().filter(entry -> entry.getDirection() == EntryDirection.DEBIT).count());
        assertEquals(1, entries.stream().filter(entry -> entry.getDirection() == EntryDirection.CREDIT).count());
        assertEquals(entries.get(0).getAmount(), entries.get(1).getAmount());
        assertEquals(1, transfers.size());
    }

    @Test
    void rejectsReusingIdempotencyKeyForDifferentTransfer() {
        TransferRequest first = new TransferRequest(source.getId(), destination.getId(),
                new BigDecimal("25.00"), "invoice 42");
        TransferRequest changed = new TransferRequest(source.getId(), destination.getId(),
                new BigDecimal("30.00"), "invoice 42");
        transferService.transfer("payment-42", first);

        assertThrows(IdempotencyConflictException.class,
                () -> transferService.transfer("payment-42", changed));
        assertEquals(new BigDecimal("75.00"), source.getBalance());
    }
}
