# Phase 2: 认证与用户模块 实现计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 实现用户认证功能，包括JWT Token生成、Spring Security配置、用户注册和登录API。

**Architecture:** 使用Spring Security + JWT实现无状态认证，密码使用BCrypt加密存储。

**Tech Stack:** Spring Security, JWT (jjwt), BCrypt

---

## 文件结构

```
src/main/java/org/example/smartcustomer/
├── config/
│   ├── SecurityConfig.java           # Security配置
│   └── CorsConfig.java               # 跨域配置
├── controller/
│   ├── AuthController.java           # 认证控制器
│   └── UserController.java           # 用户管理控制器
├── service/
│   └── UserService.java              # 用户服务
├── security/
│   ├── JwtUtils.java                 # JWT工具类
│   ├── JwtFilter.java                # JWT过滤器
│   └── UserDetailsServiceImpl.java   # 用户详情服务
├── dto/
│   ├── LoginRequest.java             # 登录请求DTO
│   ├── RegisterRequest.java          # 注册请求DTO
│   ├── AuthResponse.java             # 认证响应DTO
│   └── UserInfo.java                 # 用户信息DTO
└── exception/
    └── BusinessException.java        # 业务异常基类
```

---

## Task 1: 添加Security和JWT依赖

**Files:**
- Modify: `pom.xml`

- [ ] **Step 1: 添加依赖到pom.xml**

在 `<dependencies>` 中添加：

```xml
<!-- Spring Security -->
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-security</artifactId>
</dependency>

<!-- JWT -->
<dependency>
    <groupId>io.jsonwebtoken</groupId>
    <artifactId>jjwt-api</artifactId>
    <version>0.11.5</version>
</dependency>
<dependency>
    <groupId>io.jsonwebtoken</groupId>
    <artifactId>jjwt-impl</artifactId>
    <version>0.11.5</version>
    <scope>runtime</scope>
</dependency>
<dependency>
    <groupId>io.jsonwebtoken</groupId>
    <artifactId>jjwt-jackson</artifactId>
    <version>0.11.5</version>
    <scope>runtime</scope>
</dependency>
```

- [ ] **Step 2: 解析依赖**

Run: `mvn dependency:resolve`
Expected: 成功解析新依赖

- [ ] **Step 3: 提交变更**

```bash
git add pom.xml
git commit -m "feat: add Spring Security and JWT dependencies"
```

---

## Task 2: 创建JWT工具类

**Files:**
- Create: `src/main/java/org/example/smartcustomer/security/JwtUtils.java`

- [ ] **Step 1: 创建JwtUtils.java**

```java
package org.example.smartcustomer.security;

import io.jsonwebtoken.*;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.security.Key;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;

@Component
public class JwtUtils {
    
    @Value("${jwt.secret:defaultSecretKeyForDevelopmentPleaseChangeInProduction}")
    private String secret;
    
    @Value("${jwt.expiration:86400000}")
    private long expiration; // 24小时
    
    private Key getSigningKey() {
        return Keys.hmacShaKeyFor(secret.getBytes());
    }
    
    public String generateToken(String username, String userId) {
        Map<String, Object> claims = new HashMap<>();
        claims.put("userId", userId);
        return createToken(claims, username);
    }
    
    private String createToken(Map<String, Object> claims, String subject) {
        return Jwts.builder()
                .setClaims(claims)
                .setSubject(subject)
                .setIssuedAt(new Date(System.currentTimeMillis()))
                .setExpiration(new Date(System.currentTimeMillis() + expiration))
                .signWith(getSigningKey(), SignatureAlgorithm.HS256)
                .compact();
    }
    
    public String extractUsername(String token) {
        return extractClaim(token, Claims::getSubject);
    }
    
    public String extractUserId(String token) {
        return extractClaim(token, claims -> claims.get("userId", String.class));
    }
    
    public Date extractExpiration(String token) {
        return extractClaim(token, Claims::getExpiration);
    }
    
    private <T> T extractClaim(String token, Function<Claims, T> claimsResolver) {
        final Claims claims = extractAllClaims(token);
        return claimsResolver.apply(claims);
    }
    
    private Claims extractAllClaims(String token) {
        return Jwts.parserBuilder()
                .setSigningKey(getSigningKey())
                .build()
                .parseClaimsJws(token)
                .getBody();
    }
    
    private boolean isTokenExpired(String token) {
        return extractExpiration(token).before(new Date());
    }
    
    public boolean validateToken(String token, String username) {
        final String extractedUsername = extractUsername(token);
        return (extractedUsername.equals(username) && !isTokenExpired(token));
    }
}
```

- [ ] **Step 2: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/security/JwtUtils.java
git commit -m "feat: add JWT utility class"
```

---

## Task 3: 创建UserDetailsService实现

**Files:**
- Create: `src/main/java/org/example/smartcustomer/security/UserDetailsServiceImpl.java`

- [ ] **Step 1: 创建UserDetailsServiceImpl.java**

```java
package org.example.smartcustomer.security;

import org.example.smartcustomer.entity.User;
import org.example.smartcustomer.repository.UserRepository;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.util.Collections;

@Service
public class UserDetailsServiceImpl implements UserDetailsService {
    
    private final UserRepository userRepository;
    
    public UserDetailsServiceImpl(UserRepository userRepository) {
        this.userRepository = userRepository;
    }
    
    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new UsernameNotFoundException("用户不存在: " + username));
        
        return new org.springframework.security.core.userdetails.User(
                user.getUsername(),
                user.getPasswordHash(),
                Collections.singletonList(new SimpleGrantedAuthority("ROLE_" + user.getRole().name()))
        );
    }
}
```

- [ ] **Step 2: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/security/UserDetailsServiceImpl.java
git commit -m "feat: add UserDetailsService implementation"
```

---

## Task 4: 创建JWT过滤器

**Files:**
- Create: `src/main/java/org/example/smartcustomer/security/JwtFilter.java`

- [ ] **Step 1: 创建JwtFilter.java**

```java
package org.example.smartcustomer.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

@Component
public class JwtFilter extends OncePerRequestFilter {
    
    private final JwtUtils jwtUtils;
    private final UserDetailsServiceImpl userDetailsService;
    
    public JwtFilter(JwtUtils jwtUtils, UserDetailsServiceImpl userDetailsService) {
        this.jwtUtils = jwtUtils;
        this.userDetailsService = userDetailsService;
    }
    
    @Override
    protected void doFilterInternal(HttpServletRequest request, 
                                    HttpServletResponse response, 
                                    FilterChain filterChain) throws ServletException, IOException {
        
        final String authHeader = request.getHeader("Authorization");
        
        String username = null;
        String jwtToken = null;
        
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            jwtToken = authHeader.substring(7);
            username = jwtUtils.extractUsername(jwtToken);
        }
        
        if (username != null && SecurityContextHolder.getContext().getAuthentication() == null) {
            UserDetails userDetails = userDetailsService.loadUserByUsername(username);
            
            if (jwtUtils.validateToken(jwtToken, userDetails.getUsername())) {
                UsernamePasswordAuthenticationToken authToken = 
                    new UsernamePasswordAuthenticationToken(
                        userDetails, null, userDetails.getAuthorities());
                authToken.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                SecurityContextHolder.getContext().setAuthentication(authToken);
            }
        }
        
        filterChain.doFilter(request, response);
    }
}
```

- [ ] **Step 2: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/security/JwtFilter.java
git commit -m "feat: add JWT authentication filter"
```

---

## Task 5: 创建Security配置

**Files:**
- Create: `src/main/java/org/example/smartcustomer/config/SecurityConfig.java`

- [ ] **Step 1: 创建SecurityConfig.java**

```java
package org.example.smartcustomer.config;

import org.example.smartcustomer.security.JwtFilter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {
    
    private final JwtFilter jwtFilter;
    
    public SecurityConfig(JwtFilter jwtFilter) {
        this.jwtFilter = jwtFilter;
    }
    
    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
            .csrf(csrf -> csrf.disable())
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/api/auth/**").permitAll()
                .requestMatchers("/api/public/**").permitAll()
                .requestMatchers("/error").permitAll()
                .anyRequest().authenticated()
            )
            .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class);
        
        return http.build();
    }
    
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
    
    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration config) throws Exception {
        return config.getAuthenticationManager();
    }
}
```

- [ ] **Step 2: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/config/SecurityConfig.java
git commit -m "feat: add Spring Security configuration"
```

---

## Task 6: 创建CORS配置

**Files:**
- Create: `src/main/java/org/example/smartcustomer/config/CorsConfig.java`

- [ ] **Step 1: 创建CorsConfig.java**

```java
package org.example.smartcustomer.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Arrays;
import java.util.List;

@Configuration
public class CorsConfig {
    
    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        
        configuration.setAllowedOrigins(List.of("*"));
        configuration.setAllowedMethods(Arrays.asList("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("*"));
        configuration.setExposedHeaders(List.of("Authorization"));
        configuration.setMaxAge(3600L);
        
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        
        return source;
    }
}
```

- [ ] **Step 2: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/config/CorsConfig.java
git commit -m "feat: add CORS configuration"
```

---

## Task 7: 创建DTO类

**Files:**
- Create: `src/main/java/org/example/smartcustomer/dto/LoginRequest.java`
- Create: `src/main/java/org/example/smartcustomer/dto/RegisterRequest.java`
- Create: `src/main/java/org/example/smartcustomer/dto/AuthResponse.java`
- Create: `src/main/java/org/example/smartcustomer/dto/UserInfo.java`

- [ ] **Step 1: 创建LoginRequest.java**

```java
package org.example.smartcustomer.dto;

import lombok.Data;

@Data
public class LoginRequest {
    private String username;
    private String password;
}
```

- [ ] **Step 2: 创建RegisterRequest.java**

```java
package org.example.smartcustomer.dto;

import lombok.Data;

@Data
public class RegisterRequest {
    private String username;
    private String password;
    private String email;
}
```

- [ ] **Step 3: 创建AuthResponse.java**

```java
package org.example.smartcustomer.dto;

import lombok.Data;
import lombok.AllArgsConstructor;

@Data
@AllArgsConstructor
public class AuthResponse {
    private String token;
    private String userId;
    private String username;
    private String role;
}
```

- [ ] **Step 4: 创建UserInfo.java**

```java
package org.example.smartcustomer.dto;

import lombok.Data;
import lombok.AllArgsConstructor;

@Data
@AllArgsConstructor
public class UserInfo {
    private String id;
    private String username;
    private String email;
    private String role;
}
```

- [ ] **Step 5: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/dto/
git commit -m "feat: add authentication DTOs"
```

---

## Task 8: 创建业务异常基类

**Files:**
- Create: `src/main/java/org/example/smartcustomer/exception/BusinessException.java`

- [ ] **Step 1: 创建BusinessException.java**

```java
package org.example.smartcustomer.exception;

public class BusinessException extends RuntimeException {
    
    private String code;
    
    public BusinessException(String message) {
        super(message);
        this.code = "BIZ_001";
    }
    
    public BusinessException(String message, String code) {
        super(message);
        this.code = code;
    }
    
    public String getCode() {
        return code;
    }
}
```

- [ ] **Step 2: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/exception/BusinessException.java
git commit -m "feat: add base business exception"
```

---

## Task 9: 创建UserService

**Files:**
- Create: `src/main/java/org/example/smartcustomer/service/UserService.java`

- [ ] **Step 1: 创建UserService.java**

```java
package org.example.smartcustomer.service;

import org.example.smartcustomer.dto.AuthResponse;
import org.example.smartcustomer.dto.UserInfo;
import org.example.smartcustomer.entity.User;
import org.example.smartcustomer.exception.BusinessException;
import org.example.smartcustomer.repository.UserRepository;
import org.example.smartcustomer.security.JwtUtils;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.UUID;

@Service
public class UserService {
    
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtils jwtUtils;
    
    public UserService(UserRepository userRepository, PasswordEncoder passwordEncoder, JwtUtils jwtUtils) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtUtils = jwtUtils;
    }
    
    public User register(String username, String password, String email) {
        if (userRepository.existsByUsername(username)) {
            throw new BusinessException("用户名已存在", "USER_001");
        }
        
        User user = new User();
        user.setId(UUID.randomUUID().toString());
        user.setUsername(username);
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setEmail(email);
        user.setRole(User.UserRole.USER);
        
        return userRepository.save(user);
    }
    
    public AuthResponse login(String username, String password) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new BusinessException("用户名或密码错误", "AUTH_001"));
        
        if (!passwordEncoder.matches(password, user.getPasswordHash())) {
            throw new BusinessException("用户名或密码错误", "AUTH_001");
        }
        
        String token = jwtUtils.generateToken(username, user.getId());
        
        return new AuthResponse(token, user.getId(), user.getUsername(), user.getRole().name());
    }
    
    public UserInfo getUserInfo(String userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException("用户不存在", "USER_002"));
        
        return new UserInfo(user.getId(), user.getUsername(), user.getEmail(), user.getRole().name());
    }
    
    public User getUserById(String userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException("用户不存在", "USER_002"));
    }
}
```

- [ ] **Step 2: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/service/UserService.java
git commit -m "feat: add UserService"
```

---

## Task 10: 创建AuthController

**Files:**
- Create: `src/main/java/org/example/smartcustomer/controller/AuthController.java`

- [ ] **Step 1: 创建AuthController.java**

```java
package org.example.smartcustomer.controller;

import org.example.smartcustomer.dto.AuthResponse;
import org.example.smartcustomer.dto.LoginRequest;
import org.example.smartcustomer.dto.RegisterRequest;
import org.example.smartcustomer.entity.User;
import org.example.smartcustomer.service.UserService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    
    private final UserService userService;
    
    public AuthController(UserService userService) {
        this.userService = userService;
    }
    
    @PostMapping("/register")
    public ResponseEntity<AuthResponse> register(@RequestBody RegisterRequest request) {
        User user = userService.register(request.getUsername(), request.getPassword(), request.getEmail());
        
        // 注册成功后自动登录
        AuthResponse response = userService.login(request.getUsername(), request.getPassword());
        
        return ResponseEntity.ok(response);
    }
    
    @PostMapping("/login")
    public ResponseEntity<AuthResponse> login(@RequestBody LoginRequest request) {
        AuthResponse response = userService.login(request.getUsername(), request.getPassword());
        return ResponseEntity.ok(response);
    }
}
```

- [ ] **Step 2: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/controller/AuthController.java
git commit -m "feat: add AuthController"
```

---

## Task 11: 创建UserController

**Files:**
- Create: `src/main/java/org/example/smartcustomer/controller/UserController.java`

- [ ] **Step 1: 创建UserController.java**

```java
package org.example.smartcustomer.controller;

import org.example.smartcustomer.dto.UserInfo;
import org.example.smartcustomer.security.JwtUtils;
import org.example.smartcustomer.service.UserService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/user")
public class UserController {
    
    private final UserService userService;
    private final JwtUtils jwtUtils;
    
    public UserController(UserService userService, JwtUtils jwtUtils) {
        this.userService = userService;
        this.jwtUtils = jwtUtils;
    }
    
    @GetMapping("/info")
    public ResponseEntity<UserInfo> getUserInfo(@RequestHeader("Authorization") String authHeader) {
        String token = authHeader.substring(7); // Remove "Bearer "
        String userId = jwtUtils.extractUserId(token);
        
        UserInfo userInfo = userService.getUserInfo(userId);
        return ResponseEntity.ok(userInfo);
    }
}
```

- [ ] **Step 2: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/controller/UserController.java
git commit -m "feat: add UserController"
```

---

## Task 12: 创建认证测试

**Files:**
- Create: `src/test/java/org/example/smartcustomer/service/UserServiceTest.java`

- [ ] **Step 1: 创建UserServiceTest.java**

```java
package org.example.smartcustomer.service;

import org.example.smartcustomer.dto.AuthResponse;
import org.example.smartcustomer.entity.User;
import org.example.smartcustomer.exception.BusinessException;
import org.example.smartcustomer.repository.UserRepository;
import org.example.smartcustomer.security.JwtUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class UserServiceTest {
    
    @Mock
    private UserRepository userRepository;
    
    @Mock
    private PasswordEncoder passwordEncoder;
    
    @Mock
    private JwtUtils jwtUtils;
    
    private UserService userService;
    
    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        userService = new UserService(userRepository, passwordEncoder, jwtUtils);
    }
    
    @Test
    void testRegister_Success() {
        when(userRepository.existsByUsername("testuser")).thenReturn(false);
        when(passwordEncoder.encode("password")).thenReturn("hashedpassword");
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
        
        User user = userService.register("testuser", "password", "test@example.com");
        
        assertNotNull(user.getId());
        assertEquals("testuser", user.getUsername());
        assertEquals("hashedpassword", user.getPasswordHash());
        assertEquals(User.UserRole.USER, user.getRole());
    }
    
    @Test
    void testRegister_UserExists() {
        when(userRepository.existsByUsername("existinguser")).thenReturn(true);
        
        assertThrows(BusinessException.class, () -> {
            userService.register("existinguser", "password", "test@example.com");
        });
    }
    
    @Test
    void testLogin_Success() {
        User mockUser = new User();
        mockUser.setId("user-001");
        mockUser.setUsername("testuser");
        mockUser.setPasswordHash("hashedpassword");
        mockUser.setRole(User.UserRole.USER);
        
        when(userRepository.findByUsername("testuser")).thenReturn(Optional.of(mockUser));
        when(passwordEncoder.matches("password", "hashedpassword")).thenReturn(true);
        when(jwtUtils.generateToken("testuser", "user-001")).thenReturn("mock-token");
        
        AuthResponse response = userService.login("testuser", "password");
        
        assertEquals("mock-token", response.getToken());
        assertEquals("user-001", response.getUserId());
    }
    
    @Test
    void testLogin_InvalidPassword() {
        User mockUser = new User();
        mockUser.setPasswordHash("hashedpassword");
        
        when(userRepository.findByUsername("testuser")).thenReturn(Optional.of(mockUser));
        when(passwordEncoder.matches("wrongpassword", "hashedpassword")).thenReturn(false);
        
        assertThrows(BusinessException.class, () -> {
            userService.login("testuser", "wrongpassword");
        });
    }
}
```

- [ ] **Step 2: 运行测试**

Run: `mvn test -Dtest=UserServiceTest`
Expected: Tests pass

- [ ] **Step 3: 提交变更**

```bash
git add src/test/java/org/example/smartcustomer/service/UserServiceTest.java
git commit -m "test: add UserService tests"
```

---

## Task 13: 验证认证模块

**Files:**
- None

- [ ] **Step 1: 编译项目**

Run: `mvn clean compile`
Expected: BUILD SUCCESS

- [ ] **Step 2: 运行所有测试**

Run: `mvn test`
Expected: All tests pass

- [ ] **Step 3: 最终提交**

```bash
git add .
git commit -m "feat: complete Phase 2 - authentication and user module"
```

---

## 验收标准

1. 用户可注册（POST /api/auth/register）
2. 用户可登录获取JWT Token（POST /api/auth/login）
3. JWT Token可用于访问需要认证的API
4. 密码使用BCrypt加密存储
5. Spring Security正确配置无状态会话
6. CORS配置允许跨域请求

---

## 下一阶段

完成本阶段后，进入 **Phase 3: 对话与意图识别模块**