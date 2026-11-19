package com.ashadkhan.wallet.payment;

/**
 * What a payment method contributes once it has authorised the money: the ledger account to debit.
 *
 * @param accountId        payer's wallet (WALLET) or the network's settlement account (UPI, CARD)
 * @param instrument       masked description for receipts, e.g. "card:VISA ****4242"
 * @param gatewayReference the network's reference (UPI RRN, card authorisation code); null for WALLET
 */
public record FundingSource(long accountId, String instrument, String gatewayReference) {
}
