package com.bank.ledger.repository;

import com.bank.ledger.model.Account;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface AccountRepository extends JpaRepository<Account, UUID> {

    List<Account> findByOwnerReferenceAndSystemAccountFalseOrderByCreatedAtDesc(String ownerReference);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select account from Account account where account.id in :ids order by account.id")
    List<Account> findAllByIdForUpdate(@Param("ids") List<UUID> ids);
}
