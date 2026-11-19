package com.ashadkhan.wallet.card;

public final class CardNumbers {

    private CardNumbers() {
    }

    /**
     * Luhn (mod 10) checksum, which every real card number satisfies. Rejects typos before we
     * store anything or call a gateway.
     */
    public static boolean passesLuhn(String digits) {
        if (digits == null || digits.length() < 12) {
            return false;
        }
        int sum = 0;
        boolean doubleIt = false;
        for (int i = digits.length() - 1; i >= 0; i--) {
            int digit = digits.charAt(i) - '0';
            if (digit < 0 || digit > 9) {
                return false;
            }
            if (doubleIt) {
                digit *= 2;
                if (digit > 9) {
                    digit -= 9;
                }
            }
            sum += digit;
            doubleIt = !doubleIt;
        }
        return sum % 10 == 0;
    }

    public static String last4(String digits) {
        return digits.substring(digits.length() - 4);
    }
}
