package com.ashadkhan.wallet.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.ashadkhan.wallet.support.IntegrationTest;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.test.context.TestPropertySource;

/**
 * Primary and "replica" point at the same in-memory database here (H2 has no replication), so the
 * test can only observe routing: which connection pool served a query.
 */
@TestPropertySource(properties = {
        "spring.datasource.url=" + ReadReplicaRoutingTest.URL,
        "wallet.datasource.replica.url=" + ReadReplicaRoutingTest.URL})
class ReadReplicaRoutingTest extends IntegrationTest {

    static final String URL = "jdbc:h2:mem:replica-routing;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1";

    @Autowired
    @Qualifier("replicaDataSource")
    private HikariDataSource replica;

    @Test
    void readOnlyTransactionsUseTheReplicaAndTheMoneyPathUsesThePrimary() {
        long customer = newCustomer();
        long wallet = openWallet(customer);
        fund(wallet, "10.00");
        walletService.get(customer, wallet); // balance: read-your-writes, primary

        assertThat(replica.getHikariPoolMXBean()).as("no read-only transaction has run yet").isNull();

        walletService.statement(customer, wallet, null, null, 0, 10); // @Transactional(readOnly = true)

        assertThat(replica.getHikariPoolMXBean()).isNotNull();
        assertThat(replica.getHikariPoolMXBean().getTotalConnections()).isPositive();
    }
}
