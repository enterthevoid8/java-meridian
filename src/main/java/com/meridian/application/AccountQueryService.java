package com.meridian.application;

import com.meridian.adapters.out.persistence.AccountBalanceViewEntity;
import com.meridian.adapters.out.persistence.AccountBalanceViewRepository;
import com.meridian.adapters.out.persistence.TransactionViewEntity;
import com.meridian.adapters.out.persistence.TransactionViewRepository;
import com.meridian.domain.account.Account;
import com.meridian.domain.model.AccountStatus;
import com.meridian.domain.model.DomainExceptions.AccountNotFound;
import com.meridian.domain.ports.AccountEventStore;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * The query side of CQRS — with BOTH consistency modes exposed, because the
 * trade-off is the lesson:
 *
 * <ul>
 *   <li><b>eventual</b> (default): reads the projected view. O(1), scales
 *       horizontally, may trail the write side by milliseconds.</li>
 *   <li><b>strong</b>: rehydrates from the event store itself. Always current,
 *       but pays the fold cost — reserved for flows like "confirm before
 *       large withdrawal".</li>
 * </ul>
 */
@Service
@Transactional(readOnly = true)
public class AccountQueryService {

    private final AccountBalanceViewRepository balances;
    private final TransactionViewRepository transactions;
    private final AccountEventStore eventStore;

    public AccountQueryService(AccountBalanceViewRepository balances,
                               TransactionViewRepository transactions,
                               AccountEventStore eventStore) {
        this.balances = balances;
        this.transactions = transactions;
        this.eventStore = eventStore;
    }

    public AccountBalanceViewEntity eventualView(UUID accountId) {
        return balances.findById(accountId).orElseThrow(() -> new AccountNotFound(accountId));
    }

    public Account strongView(UUID accountId) {
        Account account = eventStore.load(accountId);
        if (account.status() == AccountStatus.NONE) {
            throw new AccountNotFound(accountId);
        }
        return account;
    }

    public List<TransactionViewEntity> recentTransactions(UUID accountId, int limit) {
        return transactions.findByAccountIdOrderByOccurredAtDesc(
                accountId, org.springframework.data.domain.PageRequest.of(0, limit));
    }
}
