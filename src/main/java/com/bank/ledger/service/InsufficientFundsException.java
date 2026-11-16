package com.bank.ledger.service;

public class InsufficientFundsException extends RuntimeException {
    public InsufficientFundsException() {
        super("Source account has insufficient funds");
    }
}
