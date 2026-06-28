package org.example.smartcustomer.repository;

import org.example.smartcustomer.entity.BusinessGlossary;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import java.util.List;
import java.util.Optional;

public interface BusinessGlossaryRepository extends JpaRepository<BusinessGlossary, Long> {
    List<BusinessGlossary> findBySystemCode(String systemCode);
    Optional<BusinessGlossary> findBySystemCodeAndTerm(String systemCode, String term);

    @Modifying
    @Query("DELETE FROM BusinessGlossary g WHERE g.systemCode = :systemCode")
    void deleteBySystemCode(String systemCode);
}
