package com.ashadkhan.wallet.config;

import java.util.Map;

import javax.sql.DataSource;

import org.springframework.jdbc.datasource.lookup.AbstractRoutingDataSource;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Sends read-only transactions to the read replica and everything else to the primary.
 * "Read-only" is the signal that a method tolerates replica lag (a few ms to seconds): statements
 * do, so they are {@code @Transactional(readOnly = true)}; the money path never is.
 */
public class ReplicaRoutingDataSource extends AbstractRoutingDataSource {

    public enum Route { PRIMARY, REPLICA }

    public ReplicaRoutingDataSource(DataSource primary, DataSource replica) {
        setTargetDataSources(Map.<Object, Object>of(Route.PRIMARY, primary, Route.REPLICA, replica));
        setDefaultTargetDataSource(primary);
    }

    @Override
    protected Object determineCurrentLookupKey() {
        return TransactionSynchronizationManager.isCurrentTransactionReadOnly() ? Route.REPLICA : Route.PRIMARY;
    }
}
