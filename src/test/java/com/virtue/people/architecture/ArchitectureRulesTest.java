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
        assertThat(classes).as("classes imported for the rules").isNotEmpty();
    }

    @Test
    @DisplayName("business rules do not depend on how they are exposed")
    void domainDoesNotDependOnTheApiLayer() {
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

    @Test
    @DisplayName("nothing in this service is named like credential material")
    void noCredentialMaterialAnywhere() {
        noFields().that().areDeclaredInClassesThat().doNotHaveSimpleName("OperatorProperties")
                .should().haveNameMatching(CREDENTIAL_NAMES)
                .because("this service owns who a person is, never how they prove it")
                .allowEmptyShould(true)
                .check(classes);
    }

    @Test
    @DisplayName("nothing calls the Auth Service")
    void noAuthClientExists() {
        noClasses().that().resideOutsideOfPackage("..client.organization..")
                .should().haveSimpleNameEndingWith("AuthClient")
                .because("tokens are verified locally; Auth is never called to authorize a request")
                .allowEmptyShould(true)
                .check(classes);
    }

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

    @Test
    @DisplayName("no operation removes a profile from a person")
    void noProfileRemovalExists() {
        noMethods().that().areDeclaredInClassesThat().resideInAnyPackage("..domain..", "..api..")
                .should().haveNameMatching("(?i).*(remove|delete|drop)(Client|Staff|Employee|Profile|Person).*")
                .because("history is never destroyed; a profile is deactivated, never removed")
                .allowEmptyShould(true)
                .check(classes);
    }

    @Test
    @DisplayName("this service listens to one message: that someone was enrolled")
    void onlyEnrollmentsAreListenedTo() {
        noMethods().that().areDeclaredInClassesThat()
                .doNotHaveSimpleName("EnrollmentCompletedConsumer").should().beAnnotatedWith(
                        org.springframework.amqp.rabbit.annotation.RabbitListener.class)
                .because("who was enrolled is all this service learns from another (017 R-1323)")
                .allowEmptyShould(true)
                .check(classes);
    }
}
