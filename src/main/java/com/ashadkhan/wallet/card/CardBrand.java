package com.ashadkhan.wallet.card;

public enum CardBrand {
    VISA, MASTERCARD, RUPAY, AMEX, OTHER;

    /** Brand from the leading digits of the card number (simplified issuer ranges). */
    public static CardBrand detect(String number) {
        if (number.startsWith("4")) {
            return VISA;
        }
        if (number.startsWith("34") || number.startsWith("37")) {
            return AMEX;
        }
        int firstTwo = Integer.parseInt(number.substring(0, 2));
        int firstFour = Integer.parseInt(number.substring(0, 4));
        if ((firstTwo >= 51 && firstTwo <= 55) || (firstFour >= 2221 && firstFour <= 2720)) {
            return MASTERCARD;
        }
        if (firstTwo == 60 || firstTwo == 65 || firstTwo == 81 || firstTwo == 82 || number.startsWith("508")) {
            return RUPAY;
        }
        return OTHER;
    }
}
