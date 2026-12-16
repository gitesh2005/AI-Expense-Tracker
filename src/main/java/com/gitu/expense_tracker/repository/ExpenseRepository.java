package com.gitu.expense_tracker.repository;

import com.gitu.expense_tracker.entity.Expense;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface ExpenseRepository extends MongoRepository<Expense, String> {

    Page<Expense> findAllByOwnerId(String ownerId, Pageable pageable);


    void deleteByIdAndOwnerId(String id, String ownerId);

    void deleteAllByOwnerId(String ownerId);
}
