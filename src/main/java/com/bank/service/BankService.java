package com.bank.service;

import com.bank.dao.AccountDao;
import com.bank.entity.Account;

import java.util.*;

public class BankService {

    private AccountDao dao = new AccountDao();

    public void createAccount(String name, double balance) {
        Account acc = new Account(name, balance);
        dao.saveAccount(acc);
        System.out.println("Account Created! ID: " + acc.getId());
    }

    public void deposit(int id, double amount) {
        Account acc = dao.getAccountById(id);

        if (acc != null) {
            acc.setBalance(acc.getBalance() + amount);
            dao.updateAccount(acc);
            System.out.println("Updated Balance: " + acc.getBalance());
        } else {
            System.out.println("Account not found!");
        }
    }

    public void withdraw(int id, double amount) {
        Account acc = dao.getAccountById(id);

        if (acc != null) {
            if (acc.getBalance() >= amount) {
                acc.setBalance(acc.getBalance() - amount);
                dao.updateAccount(acc);
                System.out.println("Updated Balance: " + acc.getBalance());
            } else {
                System.out.println("Insufficient balance!");
            }
        } else {
            System.out.println("Account not found!");
        }
    }

    public void checkBalance(int id) {
        Account acc = dao.getAccountById(id);

        if (acc != null) {
            System.out.println("Account Details:");
            System.out.println("Name: " + acc.getName());
            System.out.println("Balance: " + acc.getBalance());
        } else {
            System.out.println("Account not found!");
        }
    }
    
    public void showAllAccounts() {
        List<Account> list = dao.getAllAccounts();

        if (list.isEmpty()) {
            System.out.println("No accounts found!");
        } else {
            System.out.println("\n--- All Accounts ---");
            for (Account acc : list) {
                System.out.println("ID: " + acc.getId() +
                                   " | Name: " + acc.getName() +
                                   " | Balance: " + acc.getBalance());
            }
        }
    }
}