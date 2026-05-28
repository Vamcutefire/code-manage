package org.example.smartcustomer.controller;

import org.example.smartcustomer.dto.ApiResponse;
import org.example.smartcustomer.dto.AuthResponse;
import org.example.smartcustomer.dto.LoginRequest;
import org.example.smartcustomer.dto.RegisterRequest;
import org.example.smartcustomer.entity.User;
import org.example.smartcustomer.service.UserService;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final UserService userService;

    public AuthController(UserService userService) {
        this.userService = userService;
    }

    @PostMapping("/register")
    public ApiResponse register(@RequestBody RegisterRequest request) {
        User user = userService.register(request.getUsername(), request.getPassword(), request.getEmail());
        return ApiResponse.success("注册成功", new AuthResponse(
            userService.login(request.getUsername(), request.getPassword()),
            user.getUsername(),
            user.getId(),
            user.getRole().name()
        ));
    }

    @PostMapping("/login")
    public ApiResponse login(@RequestBody LoginRequest request) {
        String token = userService.login(request.getUsername(), request.getPassword());
        User user = userService.getUserByUsername(request.getUsername());
        return ApiResponse.success("登录成功", new AuthResponse(
            token,
            user.getUsername(),
            user.getId(),
            user.getRole().name()
        ));
    }
}