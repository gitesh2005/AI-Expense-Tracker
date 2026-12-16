package com.gitu.expense_tracker.repository;

import com.gitu.expense_tracker.entity.Expense;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.mongodb.repository.Meta;

import java.util.Optional;

public interface ExpenseRepository extends MongoRepository<Expense, String> {

    @Meta(maxExecutionTimeMs = 5000)
    Slice<Expense> findAllByOwnerId(String ownerId, Pageable pageable);

    Optional<Expense> findByOwnerIdAndCreateRequestKey(String ownerId, String createRequestKey);

    void deleteByIdAndOwnerId(String id, String ownerId);

    void deleteAllByOwnerId(String ownerId);
}
