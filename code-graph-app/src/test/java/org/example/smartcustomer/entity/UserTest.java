package org.example.smartcustomer.entity;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class UserTest {

    @Test
    void testUserCreation() {
        User user = new User();
        user.setId("user-001");
        user.setUsername("testuser");
        user.setPasswordHash("hashedpassword");
        user.setEmail("test@example.com");
        user.setRole(User.UserRole.USER);

        assertEquals("user-001", user.getId());
        assertEquals("testuser", user.getUsername());
        assertEquals("hashedpassword", user.getPasswordHash());
        assertEquals("test@example.com", user.getEmail());
        assertEquals(User.UserRole.USER, user.getRole());
    }

    @Test
    void testUserRoleEnum() {
        assertEquals(3, User.UserRole.values().length);
        assertEquals(User.UserRole.USER, User.UserRole.valueOf("USER"));
        assertEquals(User.UserRole.OPERATOR, User.UserRole.valueOf("OPERATOR"));
        assertEquals(User.UserRole.ADMIN, User.UserRole.valueOf("ADMIN"));
    }
}