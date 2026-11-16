package com.bank.ledger.repository;

import com.bank.ledger.model.IdempotencyRecord;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface IdempotencyRecordRepository extends JpaRepository<IdempotencyRecord, String> {

    @Modifying
    @Query(value = """
            INSERT INTO idempotency_records (idempotency_key)
            VALUES (:key)
            ON CONFLICT (idempotency_key) DO NOTHING
            """, nativeQuery = true)
    int claimIfAbsent(@Param("key") String key);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select record from IdempotencyRecord record where record.idempotencyKey = :key")
    Optional<IdempotencyRecord> findByIdForUpdate(@Param("key") String key);
}
