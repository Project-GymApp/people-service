package com.virtue.people.architecture;

import static org.assertj.core.api.Assertions.assertThat;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * No synchronous cross-service call may be made while a database transaction is
 * open.
 *
 * <p>The failure this prevents is quiet and expensive: a transaction that holds
 * its locks while waiting two seconds for another service to answer. Under load
 * that turns one slow dependency into a connection pool exhausted by rows nobody
 * is writing, and it looks like a database problem rather than a coupling one.
 *
 * <p>It is checked statically because at runtime it only shows up when the other
 * service is slow — which is exactly when nobody is reading test output.
 */
class TransactionBoundaryTest {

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
    @DisplayName("no transactional method calls another service")
    void transactionalMethodsMakeNoCrossServiceCalls() {
        methods().that()
                .areAnnotatedWith(org.springframework.transaction.annotation.Transactional.class)
                .should(notCallAnOutboundClient())
                .because("a transaction must not hold locks while waiting on the network "
                        + "(spec FR-105); validate first, then write")
                .allowEmptyShould(true)
                .check(classes);
    }

    @Test
    @DisplayName("no transactional class calls another service from any of its methods")
    void transactionalClassesMakeNoCrossServiceCalls() {
        methods().that().areDeclaredInClassesThat()
                .areAnnotatedWith(org.springframework.transaction.annotation.Transactional.class)
                .should(notCallAnOutboundClient())
                .because("class-level @Transactional makes every method a transaction")
                .allowEmptyShould(true)
                .check(classes);
    }

    // Reports each call as a violation, so it is used with methods(), not noMethods():
    // under noMethods() ArchUnit inverts the events and the rule could never fail.
    private static ArchCondition<JavaMethod> notCallAnOutboundClient() {
        return new ArchCondition<>("not call an outbound service client") {
            @Override
            public void check(JavaMethod method, ConditionEvents events) {
                method.getCallsFromSelf().stream()
                        .filter(call -> call.getTargetOwner().getPackageName()
                                .startsWith("com.virtue.people.client"))
                        .forEach(call -> events.add(SimpleConditionEvent.violated(
                                method, method.getFullName() + " calls " + call.getTarget()
                                        .getFullName() + " inside a transaction")));
            }
        };
    }
}
