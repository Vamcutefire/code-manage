package org.example.smartcustomer.repository;

import org.example.smartcustomer.entity.ToolRegistry;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ToolRegistryRepository extends JpaRepository<ToolRegistry, String> {

    Optional<ToolRegistry> findByName(String name);

    List<ToolRegistry> findByEnabled(Boolean enabled);

    List<ToolRegistry> findByToolType(ToolRegistry.ToolType toolType);
}