package com.bank;

import java.util.Scanner;
import com.bank.service.BankService;

public class Main {

    public static void main(String[] args) {

        Scanner sc = new Scanner(System.in);
        BankService service = new BankService();

        while (true) {
            System.out.println("\n--- Online Banking System ---");
            System.out.println("1. Create Account");
            System.out.println("2. Deposit");
            System.out.println("3. Withdraw");
            System.out.println("4. Check Balance");
            System.out.println("5. Show All Accounts");
            System.out.println("6. Exit");

            int choice = sc.nextInt();

            switch (choice) {

                case 1:
                	sc.nextLine();
                    System.out.print("Enter name: ");         
                    String name = sc.nextLine();
                    System.out.print("Enter initial balance: ");
                    double bal = sc.nextDouble();
                    service.createAccount(name, bal);
                    break;

                case 2:
                    System.out.print("Enter ID: ");
                    int dId = sc.nextInt();
                    System.out.print("Enter amount: ");
                    double dAmt = sc.nextDouble();
                    service.deposit(dId, dAmt);
                    break;

                case 3:
                    System.out.print("Enter ID: ");
                    int wId = sc.nextInt();
                    System.out.print("Enter amount: ");
                    double wAmt = sc.nextDouble();
                    service.withdraw(wId, wAmt);
                    break;

                case 4:
                    System.out.print("Enter ID: ");
                    int cId = sc.nextInt();
                    service.checkBalance(cId);
                    break;

                case 5:
                    service.showAllAccounts();
                    break;

                case 6:
                    System.out.println("Thank you!");
                    sc.close();
                    System.exit(0);

                default:
                    System.out.println("Invalid choice!");
            }
        }
    }
}