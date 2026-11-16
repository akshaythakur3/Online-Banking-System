package com.bank.ledger;

import com.bank.ledger.dto.AccountResponse;
import com.bank.ledger.dto.CreateAccountRequest;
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
import com.bank.ledger.repository.ProcessedEventRepository;
import com.bank.ledger.repository.TransferRepository;
import com.bank.ledger.service.AccountService;
import com.bank.ledger.service.TransferService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
        "ledger.outbox.enabled=false",
        "spring.kafka.listener.auto-startup=false"
})
class PaymentLedgerConcurrencyTest {

    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("payments")
            .withUsername("payments")
            .withPassword("payments");

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @Autowired private AccountRepository accountRepository;
    @Autowired private TransferRepository transferRepository;
    @Autowired private LedgerEntryRepository ledgerEntryRepository;
    @Autowired private IdempotencyRecordRepository idempotencyRecordRepository;
    @Autowired private OutboxEventRepository outboxEventRepository;
    @Autowired private ProcessedEventRepository processedEventRepository;
    @Autowired private AccountService accountService;
    @Autowired private TransferService transferService;

    @BeforeEach
    void resetLedger() {
        processedEventRepository.deleteAll();
        ledgerEntryRepository.deleteAll();
        outboxEventRepository.deleteAll();
        idempotencyRecordRepository.deleteAll();
        transferRepository.deleteAll();
        accountRepository.deleteAll();
        accountRepository.save(new Account(TransferService.CLEARING_ACCOUNT_ID,
                "PLATFORM", "Platform Clearing", "USD", true));
    }

    @Test
    void concurrentTransfersPreserveFundsAndKeepEveryTransferBalanced() throws Exception {
        AccountResponse source = createAccount("sender", "1000.00");
        AccountResponse destination = createAccount("receiver", "0.00");

        int workers = 12;
        int transfersPerWorker = 4;
        int transferCount = workers * transfersPerWorker;
        ExecutorService executor = Executors.newFixedThreadPool(12);
        CountDownLatch ready = new CountDownLatch(workers);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<List<TransferResponse>>> futures = new ArrayList<>();
            for (int worker = 0; worker < workers; worker++) {
                final int workerIndex = worker;
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    if (!start.await(10, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("Concurrent transfer start timed out");
                    }
                    List<TransferResponse> responses = new ArrayList<>();
                    for (int transfer = 0; transfer < transfersPerWorker; transfer++) {
                        int index = workerIndex * transfersPerWorker + transfer;
                        responses.add(transferService.transfer("parallel-" + index,
                                new TransferRequest(source.id(), destination.id(),
                                        new BigDecimal("10.00"), "concurrency test")));
                    }
                    return responses;
                }));
            }
            if (!ready.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Workers did not become ready");
            }
            start.countDown();
            for (Future<List<TransferResponse>> future : futures) {
                future.get(30, TimeUnit.SECONDS);
            }
        } finally {
            executor.shutdownNow();
        }

        AccountResponse updatedSource = accountService.getAccount(source.id());
        AccountResponse updatedDestination = accountService.getAccount(destination.id());
        assertEquals(new BigDecimal("600.00"), updatedSource.balance());
        assertEquals(new BigDecimal("400.00"), updatedDestination.balance());

        List<Transfer> allTransfers = transferRepository.findAll();
        assertEquals(transferCount + 1, allTransfers.size());
        for (Transfer transfer : allTransfers) {
            List<LedgerEntry> entries = ledgerEntryRepository.findByTransferIdOrderByDirection(transfer.getId());
            assertEquals(2, entries.size());
            LedgerEntry debit = entries.stream()
                    .filter(entry -> entry.getDirection() == EntryDirection.DEBIT).findFirst().orElseThrow();
            LedgerEntry credit = entries.stream()
                    .filter(entry -> entry.getDirection() == EntryDirection.CREDIT).findFirst().orElseThrow();
            assertEquals(debit.getAmount(), credit.getAmount());
        }
        assertEquals(transferCount + 1, outboxEventRepository.count());
        assertTrue(outboxEventRepository.findAll().stream().allMatch(event -> event.getPublishedAt() == null));
    }

    @Test
    void simultaneousRetriesWithSameKeyCreateOneTransfer() throws Exception {
        AccountResponse source = createAccount("sender", "100.00");
        AccountResponse destination = createAccount("receiver", "0.00");
        TransferRequest request = new TransferRequest(source.id(), destination.id(),
                new BigDecimal("15.00"), "idempotency test");
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<TransferResponse> first = executor.submit(() -> {
                start.await();
                return transferService.transfer("retry-key-1", request);
            });
            Future<TransferResponse> second = executor.submit(() -> {
                start.await();
                return transferService.transfer("retry-key-1", request);
            });
            start.countDown();
            assertEquals(first.get(30, TimeUnit.SECONDS).id(), second.get(30, TimeUnit.SECONDS).id());
        } finally {
            executor.shutdownNow();
        }

        assertEquals(new BigDecimal("85.00"), accountService.getAccount(source.id()).balance());
        assertEquals(2, transferRepository.count());
    }

    private AccountResponse createAccount(String owner, String initialBalance) {
        return accountService.createAccount(new CreateAccountRequest(owner, owner,
                "USD", new BigDecimal(initialBalance)));
    }
}
