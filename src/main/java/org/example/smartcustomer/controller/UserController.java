package org.example.smartcustomer.controller;

import org.example.smartcustomer.dto.ApiResponse;
import org.example.smartcustomer.dto.UserInfo;
import org.example.smartcustomer.entity.User;
import org.example.smartcustomer.service.UserService;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/users")
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    @GetMapping("/me")
    public ApiResponse getCurrentUser(Authentication authentication) {
        String username = authentication.getName();
        User user = userService.getUserByUsername(username);
        if (user == null) {
            return ApiResponse.error("用户不存在");
        }
        UserInfo info = new UserInfo(user.getId(), user.getUsername(), user.getEmail(), user.getRole().name());
        return ApiResponse.success("获取成功", info);
    }

    @GetMapping
    public ApiResponse getAllUsers() {
        List<UserInfo> users = userService.getAllUsers();
        return ApiResponse.success("获取成功", users);
    }

    @GetMapping("/{id}")
    public ApiResponse getUserById(@PathVariable String id) {
        User user = userService.getUserById(id);
        if (user == null) {
            return ApiResponse.error("用户不存在");
        }
        UserInfo info = new UserInfo(user.getId(), user.getUsername(), user.getEmail(), user.getRole().name());
        return ApiResponse.success("获取成功", info);
    }
}