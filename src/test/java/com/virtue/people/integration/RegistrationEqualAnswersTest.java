package com.virtue.people.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.virtue.people.support.FakeOrganization;
import com.virtue.people.support.FakeOrganization.Gym;
import com.virtue.people.support.RegistrationTestBase;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

class RegistrationEqualAnswersTest extends RegistrationTestBase {

    private static final int EACH = 200;
    private static final double INDISTINGUISHABLE = 2.23 * Math.sqrt(2.0 / EACH);

    private enum Kind {
        NOBODY,
        ACTIVE_CLIENT,
        INACTIVE_CLIENT,
        DOCUMENT_OF_ANOTHER
    }

    private record Someone(Gym gym, Map<String, Object> body) {
    }

    private static Someone someone(Kind kind, Gym gym) throws Exception {
        String email = newEmail();
        Map<String, Object> body = laura(email);
        if (kind != Kind.NOBODY) {
            UUID userId = UUID.randomUUID();
            boolean document = kind == Kind.DOCUMENT_OF_ANOTHER;
            run("INSERT INTO users (id, tenant_id, first_name, last_name, email, document_type, document_number, status, "
                            + "created_at, updated_at) VALUES (?, ?, 'Marta', 'Ríos', ?, ?, ?, 'ACTIVE', now(), now())",
                    userId, gym.tenantId(), document ? newEmail() : email, document ? "CC" : null,
                    document ? body.get("documentNumber") : null);
            run("INSERT INTO clients (id, tenant_id, user_id, status, registration_date, created_at, updated_at) "
                            + "VALUES (gen_random_uuid(), ?, ?, ?, current_date, now(), now())", gym.tenantId(), userId,
                    kind == Kind.INACTIVE_CLIENT ? "INACTIVE" : "ACTIVE");
        }
        return new Someone(gym, body);
    }

    @Test
    @DisplayName("nobody can tell by the answer, its headers or its time whether an address or a document is known")
    void tellsNothing() throws Exception {
        List<List<Someone>> rounds = new ArrayList<>();
        for (int i = 0; i < EACH + 20; i += 20) {
            Gym gym = FakeOrganization.gym();
            for (int j = 0; j < 20; j++) {
                List<Someone> round = new ArrayList<>();
                for (Kind kind : Kind.values()) {
                    round.add(someone(kind, gym));
                }
                rounds.add(round);
            }
        }

        long[][] times = new long[Kind.values().length][EACH];
        Set<String> shapes = new HashSet<>();
        for (int i = 0; i < rounds.size(); i++) {
            for (int k = 0; k < Kind.values().length; k++) {
                int kind = (k + i) % Kind.values().length;
                Someone sender = rounds.get(i).get(kind);
                long start = System.nanoTime();
                MockHttpServletResponse response = send(sender.gym(), sender.body());
                long took = System.nanoTime() - start;
                if (i >= 20) {
                    times[kind][i - 20] = took;
                }
                Map<String, Object> answer = read(response);
                shapes.add(response.getStatus() + " " + answer.keySet() + ((String) answer.get("correction")).length()
                        + response.getHeaderNames().stream().filter(h -> !h.equals("X-Correlation-Id")).sorted().map(h -> h + "=" + response.getHeaders(h)).toList());
            }
        }
        assertThat(shapes).hasSize(1);
        for (Kind kind : Kind.values()) {
            assertThat(distance(times[Kind.NOBODY.ordinal()], times[kind.ordinal()]))
                    .as("Kolmogorov-Smirnov distance of the times of " + kind).isLessThan(INDISTINGUISHABLE);
        }
    }

    private static double distance(long[] a, long[] b) {
        double widest = 0;
        for (long[] sample : List.of(a, b)) {
            for (long time : sample) {
                widest = Math.max(widest, Math.abs(share(a, time) - share(b, time)));
            }
        }
        return widest;
    }

    private static double share(long[] sample, long time) {
        return (double) Arrays.stream(sample).filter(t -> t <= time).count() / sample.length;
    }
}
