package org.example.smartcustomer.repository;

import org.example.smartcustomer.entity.ExecutionStep;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ExecutionStepRepository extends JpaRepository<ExecutionStep, String> {

    List<ExecutionStep> findByDocumentId(String documentId);

    List<ExecutionStep> findByToolName(String toolName);

    List<ExecutionStep> findByOperationType(ExecutionStep.OperationType operationType);
}