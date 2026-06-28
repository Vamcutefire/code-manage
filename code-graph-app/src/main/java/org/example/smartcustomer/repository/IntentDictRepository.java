package org.example.smartcustomer.repository;

import org.example.smartcustomer.entity.IntentDict;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import java.util.List;
import java.util.Optional;

public interface IntentDictRepository extends JpaRepository<IntentDict, Long> {
    List<IntentDict> findBySystemCode(String systemCode);
    Optional<IntentDict> findBySystemCodeAndIntentAndScope(String systemCode, String intent, String scope);

    @Modifying
    @Query("DELETE FROM IntentDict i WHERE i.systemCode = :systemCode")
    void deleteBySystemCode(String systemCode);
}
