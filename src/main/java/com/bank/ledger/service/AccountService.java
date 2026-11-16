package com.bank.ledger.service;

import com.bank.ledger.dto.AccountResponse;
import com.bank.ledger.dto.CreateAccountRequest;
import com.bank.ledger.dto.LedgerEntryResponse;
import com.bank.ledger.model.Account;
import com.bank.ledger.repository.AccountRepository;
import com.bank.ledger.repository.LedgerEntryRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
public class AccountService {

    private final AccountRepository accountRepository;
    private final LedgerEntryRepository ledgerEntryRepository;
    private final TransferService transferService;

    public AccountService(AccountRepository accountRepository, LedgerEntryRepository ledgerEntryRepository,
                         TransferService transferService) {
        this.accountRepository = accountRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.transferService = transferService;
    }

    @Transactional
    public AccountResponse createAccount(CreateAccountRequest request) {
        String currency = request.currency().toUpperCase(Locale.ROOT);
        if (!"USD".equals(currency)) {
            throw new IllegalArgumentException("This demo currently supports USD accounts only");
        }
        Account account = new Account(UUID.randomUUID(), request.ownerReference().trim(),
                request.name().trim(), currency, false);
        accountRepository.saveAndFlush(account);
        BigDecimal initialBalance = request.initialBalance().setScale(2);
        if (initialBalance.signum() > 0) {
            transferService.fundOpeningBalance(account, initialBalance);
        }
        return AccountResponse.from(accountRepository.findById(account.getId())
                .orElseThrow(() -> new IllegalStateException("New account was not persisted")));
    }

    @Transactional(readOnly = true)
    public AccountResponse getAccount(UUID id) {
        Account account = accountRepository.findById(id)
                .orElseThrow(() -> new AccountNotFoundException("Account not found"));
        if (account.isSystemAccount()) {
            throw new AccountNotFoundException("Account not found");
        }
        return AccountResponse.from(account);
    }

    @Transactional(readOnly = true)
    public List<AccountResponse> getAccounts(String ownerReference) {
        if (ownerReference == null || ownerReference.isBlank()) {
            throw new IllegalArgumentException("ownerReference is required");
        }
        return accountRepository.findByOwnerReferenceAndSystemAccountFalseOrderByCreatedAtDesc(ownerReference.trim())
                .stream().map(AccountResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public List<LedgerEntryResponse> getLedgerEntries(UUID accountId) {
        getAccount(accountId);
        return ledgerEntryRepository.findByAccountIdOrderByCreatedAtDesc(accountId)
                .stream().map(LedgerEntryResponse::from).toList();
    }
}
