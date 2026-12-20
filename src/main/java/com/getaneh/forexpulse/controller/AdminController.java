
package com.getaneh.forexpulse.controller;

import com.getaneh.forexpulse.dto.UserApprovalResponse;
import com.getaneh.forexpulse.service.AdminService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/admin/users")
@PreAuthorize("hasRole('ADMIN')")
public class AdminController {

    private final AdminService adminService;

    public AdminController(AdminService adminService) {
        this.adminService = adminService;
    }

    @GetMapping("/pending")
    public ResponseEntity<List<UserApprovalResponse>> getPendingUsers() {

        return ResponseEntity.ok(adminService.getPendingUsers());
    }

    @PatchMapping("/{id}/approve")
    public ResponseEntity<UserApprovalResponse> approveUser(
            @PathVariable Long id) {

        return ResponseEntity.ok(adminService.approveUser(id));
    }
}
