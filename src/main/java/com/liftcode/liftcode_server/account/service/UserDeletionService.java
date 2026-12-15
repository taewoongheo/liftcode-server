package com.liftcode.liftcode_server.account.service;

import com.liftcode.liftcode_server.account.domain.AccountDeletionJob;
import com.liftcode.liftcode_server.account.repository.AccountDeletionJobRepository;
import com.liftcode.liftcode_server.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class UserDeletionService {

    private final UserRepository userRepository;
    private final AccountDeletionJobRepository accountDeletionJobRepository;

    /**
     * Deletes the user and stores the work left at outside services in one transaction.
     * Foreign keys delete the user's data. The lock waits for a running push, and makes
     * a concurrent deletion find no user.
     */
    @Transactional
    public void deleteUser(UUID userId, String appleRefreshToken) {
        userRepository.findForUpdateById(userId).ifPresent(user -> {
            accountDeletionJobRepository.save(new AccountDeletionJob(userId, appleRefreshToken));
            userRepository.delete(user);
        });
    }
}
