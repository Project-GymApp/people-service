package com.virtue.people.architecture;

import static org.assertj.core.api.Assertions.assertThat;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Structural rules the build enforces, so the boundaries this service promised
 * cannot erode quietly.
 *
 * <p>Several of these guard requirements whose implementation is an
 * <em>absence</em> — no credential material, no delete path, no Auth client, no
 * membership data. An absence has nothing to test at runtime, so the only way to
 * keep it true is to assert that nobody has added the thing.
 */
class ArchitectureRulesTest {

    private static final String CREDENTIAL_NAMES =
            "(?i).*(password|passwd|secret|credential|lastLogin|last_login|lastSignIn"
                    + "|failedAttempt|failed_attempt|otpCode|passwordSalt).*";

    private static JavaClasses classes;

    @BeforeAll
    static void importClasses() {
        classes = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.virtue.people");
        // An ArchUnit that cannot read this Java version imports nothing, and every rule
        // below would then pass over an empty set.
        assertThat(classes).as("classes imported for the rules").isNotEmpty();
    }

    @Test
    @DisplayName("business rules do not depend on how they are exposed")
    void domainDoesNotDependOnTheApiLayer() {
        // ..api.error.. is excluded on purpose: refusing an operation is a
        // domain decision, and the alternative is a parallel exception
        // hierarchy that exists only to be translated at the boundary.
        noClasses().that().resideInAPackage("..domain..")
                .should().dependOnClassesThat(
                        JavaClass.Predicates.resideInAPackage("..api..")
                                .and(DescribedPredicate.not(
                                        JavaClass.Predicates.resideInAPackage("..api.error.."))))
                .because("business rules must not depend on the transport around them")
                .allowEmptyShould(true)
                .check(classes);
    }

    @Test
    @DisplayName("controllers do not query storage directly")
    void controllersDoNotUseRepositoriesDirectly() {
        noClasses().that().resideInAPackage("..api..")
                .should().dependOnClassesThat().haveSimpleNameEndingWith("Repository")
                .because("a controller that queries storage holds a rule that belongs in the domain")
                .allowEmptyShould(true)
                .check(classes);
    }

    @Test
    @DisplayName("entities never leak into a published contract")
    void controllersDoNotReturnEntities() {
        noMethods().that().areDeclaredInClassesThat().resideInAPackage("..api..")
                .should().haveRawReturnType(DescribedPredicate.describe("an @Entity type",
                        javaClass -> javaClass.isAnnotatedWith(jakarta.persistence.Entity.class)))
                .because("a contract is deliberately narrower than the internal model (001 FR-254)")
                .allowEmptyShould(true)
                .check(classes);
    }

    /** Credentials live in Auth and nowhere else. */
    @Test
    @DisplayName("nothing in this service is named like credential material")
    void noCredentialMaterialAnywhere() {
        // The operator credential configures this service's own operator port;
        // it is not anyone's credential material.
        noFields().that().areDeclaredInClassesThat().doNotHaveSimpleName("OperatorProperties")
                .should().haveNameMatching(CREDENTIAL_NAMES)
                .because("this service owns who a person is, never how they prove it")
                .allowEmptyShould(true)
                .check(classes);
    }

    /** An Auth outage must not be able to stop this service. */
    @Test
    @DisplayName("nothing calls the Auth Service")
    void noAuthClientExists() {
        noClasses().that().resideOutsideOfPackage("..client.organization..")
                .should().haveSimpleNameEndingWith("AuthClient")
                .because("tokens are verified locally; Auth is never called to authorize a request")
                .allowEmptyShould(true)
                .check(classes);
    }

    /** Another service's history is not stored here. */
    @Test
    @DisplayName("no membership, charge or payment data is persisted here")
    void noForeignBusinessDataIsPersisted() {
        noClasses().that().areAnnotatedWith(jakarta.persistence.Entity.class)
                .should().haveSimpleNameStartingWith("Membership")
                .orShould().haveSimpleNameStartingWith("Charge")
                .orShould().haveSimpleNameStartingWith("Payment")
                .orShould().haveSimpleNameStartingWith("Enrollment")
                .because("Membership and Billing owns those; a copy here would be a second source of truth")
                .allowEmptyShould(true)
                .check(classes);
    }

    /** Deactivation is the only exit from a profile. */
    @Test
    @DisplayName("no operation removes a profile from a person")
    void noProfileRemovalExists() {
        noMethods().that().areDeclaredInClassesThat().resideInAnyPackage("..domain..", "..api..")
                .should().haveNameMatching("(?i).*(remove|delete|drop)(Client|Staff|Employee|Profile|Person).*")
                .because("history is never destroyed; a profile is deactivated, never removed")
                .allowEmptyShould(true)
                .check(classes);
    }

    /** Consuming another service's events is a dependency on it. */
    @Test
    @DisplayName("this service listens to no messages")
    void noMessageListenersExist() {
        noMethods().should().beAnnotatedWith(
                        org.springframework.amqp.rabbit.annotation.RabbitListener.class)
                .because("this service publishes; it consumes nothing in the MVP")
                .allowEmptyShould(true)
                .check(classes);
    }
}
