package org.example.smartcustomer.repository;

import org.example.smartcustomer.entity.JiraLabels;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface JiraLabelsRepository extends JpaRepository<JiraLabels, Long> {

    List<JiraLabels> findByJiraId(String jiraId);

    List<JiraLabels> findByLabel(String label);

    List<JiraLabels> findByLabelType(JiraLabels.LabelType labelType);
}