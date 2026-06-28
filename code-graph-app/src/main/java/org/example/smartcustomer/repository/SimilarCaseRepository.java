package org.example.smartcustomer.repository;

import org.example.smartcustomer.entity.SimilarCase;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface SimilarCaseRepository extends JpaRepository<SimilarCase, Long> {

    List<SimilarCase> findBySourceJiraId(String sourceJiraId);

    List<SimilarCase> findBySimilarJiraId(String similarJiraId);
}