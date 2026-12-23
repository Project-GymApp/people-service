package com.virtue.people.domain.person;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface PersonRepository extends JpaRepository<Person, UUID> {

    Optional<Person> findByIdAndTenantId(UUID id, UUID tenantId);

    @Query("select p from Person p where p.tenantId = :tenantId and lower(p.email) = lower(:email)")
    Optional<Person> findByTenantAndEmail(UUID tenantId, String email);

    @Query("select p.status as person, c.status as client from Person p left join Client c on c.userId = p.id "
            + "where p.tenantId = :tenantId and lower(p.email) = lower(:email)")
    Optional<Standing> standing(UUID tenantId, String email);

    interface Standing {

        ActivationStatus getPerson();

        ActivationStatus getClient();

        default boolean isInactive() {
            return getPerson() == ActivationStatus.INACTIVE || getClient() == ActivationStatus.INACTIVE;
        }
    }

    @Query("select p from Person p where p.tenantId = :tenantId "
            + "and p.documentType = :documentType and p.documentNumber = :documentNumber")
    Optional<Person> findByTenantAndDocument(UUID tenantId, String documentType,
            String documentNumber);
}
