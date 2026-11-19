package com.ashadkhan.wallet.alert;

/** Delivers an alert. A production channel (SES email, SNS SMS, an operations pager) is one more implementation. */
interface AlertSender {

    void send(Alert alert);
}
