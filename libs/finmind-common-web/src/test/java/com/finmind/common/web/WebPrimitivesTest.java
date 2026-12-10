package com.finmind.common.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class WebPrimitivesTest {

    @Test
    void correlationIdFilterPreservesValidUuidAndMintsWhenMissing() throws Exception {
        CorrelationIdFilter filter = new CorrelationIdFilter();

        UUID expected = UUID.randomUUID();
        MockHttpServletRequest req1 = new MockHttpServletRequest();
        req1.addHeader(CorrelationIdFilter.HEADER_NAME, expected.toString());
        MockHttpServletResponse res1 = new MockHttpServletResponse();
        filter.doFilter(req1, res1, new MockFilterChain());
        assertThat(res1.getHeader(CorrelationIdFilter.HEADER_NAME)).isEqualTo(expected.toString());

        MockHttpServletRequest req2 = new MockHttpServletRequest();
        req2.addHeader(CorrelationIdFilter.HEADER_NAME, "not-a-uuid");
        MockHttpServletResponse res2 = new MockHttpServletResponse();
        filter.doFilter(req2, res2, new MockFilterChain());
        assertThat(UUID.fromString(res2.getHeader(CorrelationIdFilter.HEADER_NAME))).isNotNull();
    }

    @Test
    void problemDetailGeneratesUuidV7AndStandardUri() {
        UUID id = ApiProblemDetail.newEntityUuidV7();
        assertThat(id.version()).isEqualTo(7);

        ApiProblemDetail problem = ApiProblemDetail.of(
                404, "RESOURCE_NOT_FOUND", "Not Found", "Resource not found", "/api/v1/transactions/1",
                id, false, null, null, null);
        assertThat(problem.type()).isEqualTo("https://api.finmind.app/errors/resource-not-found");
        assertThat(problem.correlationId()).isEqualTo(id);
        assertThat(problem.fieldErrors()).isEmpty();
    }
}
