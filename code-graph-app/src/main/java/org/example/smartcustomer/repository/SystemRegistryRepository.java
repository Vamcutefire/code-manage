package org.example.smartcustomer.repository;

import org.example.smartcustomer.entity.SystemRegistry;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface SystemRegistryRepository extends JpaRepository<SystemRegistry, Long> {
    Optional<SystemRegistry> findBySystemCode(String systemCode);
}
