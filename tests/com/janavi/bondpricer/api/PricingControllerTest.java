package com.janavi.bondpricer.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.janavi.bondpricer.daycount.DayCount;
import com.janavi.bondpricer.domain.BusinessDayConvention;
import com.janavi.bondpricer.domain.Frequency;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
class PricingControllerTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private ObjectMapper mapper;
    @Autowired
    private PricingService service;

    private static PricingRequest request(LocalDate settlement, BigDecimal yield, BigDecimal cleanPrice) {
        return new PricingRequest(new BigDecimal("1000"), new BigDecimal("0.06"), Frequency.SEMI_ANNUAL,
                LocalDate.of(2024, 1, 15), LocalDate.of(2026, 1, 15), DayCount.THIRTY_360,
                BusinessDayConvention.NONE, settlement, yield, cleanPrice, null);
    }

    private MvcResult send(String path, String body) throws Exception {
        return mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();
    }

    private JsonNode json(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString());
    }

    @Test
    void singlePriceReturnsPricesAndRisk() throws Exception {
        PricingRequest req = request(LocalDate.of(2024, 1, 15), new BigDecimal("0.08"), null);
        MvcResult res = send("/api/v1/price", mapper.writeValueAsString(req));

        assertEquals(200, res.getResponse().getStatus());
        JsonNode body = json(res);
        assertTrue(body.get("ok").asBoolean());
        assertEquals(96.3701048, body.get("dirtyPrice").asDouble(), 1e-5);
        assertTrue(body.has("modifiedDuration"));
    }

    @Test
    void invalidSingleRequestReturns400WithMessage() throws Exception {
        PricingRequest req = request(LocalDate.of(2024, 1, 15), null, null);
        MvcResult res = send("/api/v1/price", mapper.writeValueAsString(req));

        assertEquals(400, res.getResponse().getStatus());
        JsonNode body = json(res);
        assertFalse(body.get("ok").asBoolean());
        assertTrue(body.get("error").asText().contains("exactly one"));
    }

    @Test
    void malformedJsonReturns400() throws Exception {
        assertEquals(400, send("/api/v1/price", "{not json").getResponse().getStatus());
    }

    @Test
    void parallelBatchMatchesSequentialResultsAndKeepsOrder() throws Exception {
        List<PricingRequest> items = new ArrayList<>();
        for (int i = 0; i < 500; i++) {
            items.add(request(LocalDate.of(2024, 1, 15).plusDays(i % 300), BigDecimal.valueOf(100 + i, 4), null));
        }
        MvcResult res = send("/api/v1/price/batch", mapper.writeValueAsString(new BatchRequest(items)));

        assertEquals(200, res.getResponse().getStatus());
        JsonNode body = json(res);
        assertEquals(500, body.get("count").asInt());
        assertEquals(500, body.get("succeeded").asInt());

        for (int i = 0; i < items.size(); i++) {
            PricingResponse expected = service.price(items.get(i));
            JsonNode actual = body.get("results").get(i);
            assertEquals(0, expected.dirtyPrice().compareTo(actual.get("dirtyPrice").decimalValue()), "item " + i);
            assertEquals(0, expected.yield().compareTo(actual.get("yield").decimalValue()), "item " + i);
            assertEquals(expected.modifiedDuration(), actual.get("modifiedDuration").asDouble(), 0.0, "item " + i);
        }
    }

    @Test
    void oneBadItemDoesNotFailTheBatch() throws Exception {
        List<PricingRequest> items = List.of(
                request(LocalDate.of(2024, 3, 1), new BigDecimal("0.08"), null),
                request(LocalDate.of(2024, 3, 1), null, null),                      // invalid
                request(LocalDate.of(2024, 6, 1), new BigDecimal("0.05"), null));
        MvcResult res = send("/api/v1/price/batch", mapper.writeValueAsString(new BatchRequest(items)));

        assertEquals(200, res.getResponse().getStatus());
        JsonNode body = json(res);
        assertEquals(3, body.get("count").asInt());
        assertEquals(2, body.get("succeeded").asInt());
        assertEquals(1, body.get("failed").asInt());
        assertTrue(body.get("results").get(0).get("ok").asBoolean());
        assertFalse(body.get("results").get(1).get("ok").asBoolean());
        assertTrue(body.get("results").get(2).get("ok").asBoolean());
    }

    @Test
    void emptyBatchReturns400() throws Exception {
        assertEquals(400, send("/api/v1/price/batch", "{\"items\":[]}").getResponse().getStatus());
    }

    @Test
    void oversizedBatchReturns400() throws Exception {
        BatchRequest tooBig = new BatchRequest(Collections.nCopies(PricingController.MAX_BATCH + 1, null));
        assertEquals(400, send("/api/v1/price/batch", mapper.writeValueAsString(tooBig))
                .getResponse().getStatus());
    }
    @Test
    void batchOrderIsPreservedAcrossChunkBoundaries() throws Exception {
        for (int size : new int[] {1, 2, 13, 97, 1001}) {
            List<PricingRequest> items = new ArrayList<>();
            for (int i = 0; i < size; i++) {
                items.add(request(LocalDate.of(2024, 1, 15).plusDays(i % 300), BigDecimal.valueOf(100 + i, 4), null));
            }
            JsonNode body = json(send("/api/v1/price/batch", mapper.writeValueAsString(new BatchRequest(items))));
            assertEquals(size, body.get("count").asInt());
            for (int i = 0; i < size; i++) {
                assertEquals(0, service.price(items.get(i)).dirtyPrice()
                        .compareTo(body.get("results").get(i).get("dirtyPrice").decimalValue()),
                        "size " + size + " item " + i);
            }
        }
    }
}