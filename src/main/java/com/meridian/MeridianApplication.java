package com.meridian;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * MERIDIAN — Event-Sourced Core Banking Platform.
 *
 * Start here, then read in this order:
 *   1. domain/account/Account.java        (the pure decide/evolve aggregate)
 *   2. domain/ports/                       (the hexagon's edges)
 *   3. application/AccountCommandService   (write path)
 *   4. adapters/out/persistence/JpaEventStore (event store + outbox + snapshots)
 *   5. application/TransferOrchestrator    (saga with compensation)
 *   6. application/ProjectionDispatcher    (read path)
 *
 * @EnableScheduling → outbox relay + saga recovery loops
 * @EnableAsync      → in-process projections stay off the publisher thread
 */
@SpringBootApplication
@EnableScheduling
@EnableAsync
public class MeridianApplication {

    public static void main(String[] args) {
        SpringApplication.run(MeridianApplication.class, args);
    }
}
