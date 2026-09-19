package com.virtue.people.domain.field;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PersonFieldValueRepository extends JpaRepository<PersonFieldValue, UUID> {

    List<PersonFieldValue> findByUserIdAndTenantId(UUID userId, UUID tenantId);

    Optional<PersonFieldValue> findByUserIdAndFieldIdAndTenantId(UUID userId, UUID fieldId,
            UUID tenantId);
}
