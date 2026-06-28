package org.example.smartcustomer.repository;

import org.example.smartcustomer.entity.OperationFlow;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface OperationFlowRepository extends JpaRepository<OperationFlow, String> {

    Optional<OperationFlow> findByOperationName(String operationName);

    List<OperationFlow> findByStatus(OperationFlow.FlowStatus status);

    List<OperationFlow> findByDocumentId(String documentId);

    List<OperationFlow> findBySystem(String system);
}