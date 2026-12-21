package com.gitu.expense_tracker.service;

import com.gitu.expense_tracker.entity.User;
import com.gitu.expense_tracker.repository.UserRepository;
import com.mongodb.client.result.UpdateResult;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AccountSecurityServiceTest {
    @Test
    void workerPersistsOnlyTheDigestAndSendsTheMatchingSingleProof() throws Exception {
        MongoTemplate mongo = mock(MongoTemplate.class);
        AccountMail mail = mock(AccountMail.class);
        when(mail.enabled()).thenReturn(true);
        when(mongo.updateFirst(any(Query.class), any(Update.class), eq(User.class)))
                .thenReturn(UpdateResult.acknowledged(1, 1L, null));
        var service = new AccountSecurityService(mongo, mock(UserRepository.class), mock(PasswordEncoder.class), mail);
        try {
            service.request("SYNTHETIC@example.test", AccountSecurityService.Purpose.RESET);
            var token = ArgumentCaptor.forClass(String.class);
            verify(mail, timeout(2000)).send(eq("synthetic@example.test"), eq(AccountSecurityService.Purpose.RESET), token.capture());
            var stored = ArgumentCaptor.forClass(Update.class);
            verify(mongo).updateFirst(any(Query.class), stored.capture(), eq(User.class));
            String raw = token.getValue();
            var fields = stored.getValue().getUpdateObject().get("$set", org.bson.Document.class);
            assertTrue(raw.matches("[A-Za-z0-9_-]{43}"));
            assertEquals(AccountSecurityService.digest(raw), fields.getString("passwordResetHash"));
            assertFalse(fields.values().contains(raw));
        } finally {
            service.stopDelivery();
        }
    }
}
