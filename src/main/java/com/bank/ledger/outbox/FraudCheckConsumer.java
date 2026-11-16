package com.bank.ledger.outbox;

import com.bank.ledger.dto.TransferEvent;
import com.bank.ledger.model.ProcessedEvent;
import com.bank.ledger.repository.ProcessedEventRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

@Component
public class FraudCheckConsumer {

    private static final Logger log = LoggerFactory.getLogger(FraudCheckConsumer.class);
    private final ObjectMapper objectMapper;
    private final ProcessedEventRepository processedEventRepository;
    private final MeterRegistry meterRegistry;
    private final BigDecimal reviewThreshold;

    public FraudCheckConsumer(ObjectMapper objectMapper, ProcessedEventRepository processedEventRepository,
                              MeterRegistry meterRegistry,
                              @Value("${ledger.fraud.review-threshold:10000.00}") BigDecimal reviewThreshold) {
        this.objectMapper = objectMapper;
        this.processedEventRepository = processedEventRepository;
        this.meterRegistry = meterRegistry;
        this.reviewThreshold = reviewThreshold;
    }

    @KafkaListener(topics = "${ledger.kafka.transfer-events-topic}")
    @Transactional
    public void checkTransfer(String payload) {
        TransferEvent event;
        try {
            event = objectMapper.readValue(payload, TransferEvent.class);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Invalid transfer event payload", exception);
        }
        if (processedEventRepository.existsById(event.eventId())) {
            return;
        }
        processedEventRepository.save(new ProcessedEvent(event.eventId()));

        if (event.amount().compareTo(reviewThreshold) >= 0) {
            meterRegistry.counter("ledger.fraud.review", "currency", event.currency()).increment();
            log.warn("Transfer {} queued for manual review: amount {} {}",
                    event.transferId(), event.amount(), event.currency());
        } else {
            log.info("Transfer {} passed the demo fraud check", event.transferId());
        }
    }
}
