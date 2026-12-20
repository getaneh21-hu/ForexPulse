
package com.getaneh.forexpulse.service;

import com.getaneh.forexpulse.dto.UserApprovalResponse;
import com.getaneh.forexpulse.entity.User;
import com.getaneh.forexpulse.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@Service
public class AdminService {

    private static final String USER_ROLE = "USER";

    private final UserRepository userRepository;

    public AdminService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Transactional(readOnly = true)
    public List<UserApprovalResponse> getPendingUsers() {

        return userRepository
                .findByRoleAndEnabledFalseOrderByCreatedAtAsc(USER_ROLE)
                .stream()
                .map(UserApprovalResponse::new)
                .toList();
    }

    @Transactional
    public UserApprovalResponse approveUser(Long userId) {

        User user = userRepository
                .findByIdAndRoleAndEnabledFalse(userId, USER_ROLE)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Pending user account not found."
                ));

        user.setEnabled(true);

        User approvedUser = userRepository.save(user);

        return new UserApprovalResponse(approvedUser);
    }
}
