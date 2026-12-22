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

class TransactionBoundaryTest {

    private static JavaClasses classes;

    @BeforeAll
    static void importClasses() {
        classes = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.virtue.people");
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
