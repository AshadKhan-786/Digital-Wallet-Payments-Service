package com.ashadkhan.wallet.config;

import javax.sql.DataSource;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.jdbc.DataSourceBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.datasource.LazyConnectionDataSourceProxy;

/**
 * Active only when wallet.datasource.replica.url is set (in AWS: the RDS read replica endpoint).
 * Without it the application uses Spring Boot's single auto-configured DataSource.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "wallet.datasource.replica", name = "url")
public class ReadReplicaRoutingConfig {

    @Bean
    @ConfigurationProperties("spring.datasource.hikari")
    public HikariDataSource primaryDataSource(DataSourceProperties properties) {
        HikariDataSource primary = properties.initializeDataSourceBuilder().type(HikariDataSource.class).build();
        primary.setPoolName("primary");
        return primary;
    }

    @Bean
    public HikariDataSource replicaDataSource(DataSourceProperties properties,
                                              @Value("${wallet.datasource.replica.url}") String url,
                                              @Value("${wallet.datasource.replica.username:}") String username,
                                              @Value("${wallet.datasource.replica.password:}") String password) {
        HikariDataSource replica = DataSourceBuilder.create().type(HikariDataSource.class)
                .url(url)
                .username(username.isEmpty() ? properties.determineUsername() : username)
                .password(password.isEmpty() ? properties.determinePassword() : password)
                .build();
        replica.setPoolName("replica");
        replica.setReadOnly(true);
        return replica;
    }

    /**
     * The DataSource JPA and Flyway use. The lazy proxy matters: Spring opens the JDBC connection
     * before it marks the transaction read-only, so without the proxy every transaction would be
     * routed as read-write. The proxy fetches the real connection at the first SQL statement.
     */
    @Bean
    @Primary
    public DataSource dataSource(@Qualifier("primaryDataSource") DataSource primary,
                                 @Qualifier("replicaDataSource") DataSource replica) {
        ReplicaRoutingDataSource routing = new ReplicaRoutingDataSource(primary, replica);
        routing.afterPropertiesSet();
        return new LazyConnectionDataSourceProxy(routing);
    }
}
