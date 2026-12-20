package com.gitu.expense_tracker.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;
import lombok.ToString;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.index.Indexed;

import java.time.Instant;

@Document(collection = "users")
@Data
public class User {

    @Id
    private String id;

    @Indexed(unique = true)
    private String email;

    @JsonIgnore
    @ToString.Exclude
    private String passwordHash;

    @JsonIgnore
    @ToString.Exclude
    private String credentialVersion;

    private Instant emailVerifiedAt;

    @JsonIgnore
    @ToString.Exclude
    @Indexed(sparse = true)
    private String passwordResetHash;

    @JsonIgnore
    private Instant passwordResetUntil;

    @JsonIgnore
    @ToString.Exclude
    @Indexed(sparse = true)
    private String emailVerificationHash;

    @JsonIgnore
    private Instant emailVerificationUntil;

    @CreatedDate
    private Instant createdAt;
}
