package com.virtue.people.domain.field;

import com.virtue.people.domain.person.ActivationStatus;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface PersonFieldRepository extends JpaRepository<PersonField, UUID> {

    Optional<PersonField> findByIdAndTenantId(UUID id, UUID tenantId);

    List<PersonField> findByTenantIdOrderByDisplayOrderAscNameAsc(UUID tenantId);

    List<PersonField> findByTenantIdAndStatusOrderByDisplayOrderAscNameAsc(
            UUID tenantId, ActivationStatus status);

    @Query("select f from PersonField f where f.tenantId = :tenantId and lower(f.name) = :name")
    Optional<PersonField> findByTenantAndName(UUID tenantId, String name);
}
