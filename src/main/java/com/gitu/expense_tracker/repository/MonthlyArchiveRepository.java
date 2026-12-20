package com.gitu.expense_tracker.repository;

import com.gitu.expense_tracker.entity.MonthlyArchive;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.mongodb.repository.Meta;

public interface MonthlyArchiveRepository extends MongoRepository<MonthlyArchive, String> {

    @Meta(maxExecutionTimeMs = 5000)
    Slice<MonthlyArchive> findAllByOwnerId(String ownerId, Pageable pageable);

    void deleteByIdAndOwnerId(String id, String ownerId);
}
