package com.janavi.bondpricer.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class EndOfMonthApiTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private ObjectMapper mapper;

    private BigDecimal accrued(String extraJson) throws Exception {
        String body = "{\"faceValue\":1000,\"couponRate\":0.06,\"frequency\":\"SEMI_ANNUAL\","
                + "\"issueDate\":\"2024-08-31\",\"maturityDate\":\"2026-02-28\",\"dayCount\":\"THIRTY_360\","
                + "\"businessDayConvention\":\"NONE\",\"settlementDate\":\"2025-05-31\",\"yield\":0.06"
                + extraJson + "}";
        String response = mvc.perform(post("/api/v1/price").contentType(MediaType.APPLICATION_JSON).content(body))
                .andReturn().getResponse().getContentAsString();
        JsonNode node = mapper.readTree(response);
        assertTrue(node.get("ok").asBoolean(), response);
        return node.get("accruedInterest").decimalValue();
    }

    @Test
    void endOfMonthFlagIsReadFromJsonAndChangesAccrual() throws Exception {
        // 30/360: elapsed 93 days; period is 180 days (28 Aug end) or 183 days (31 Aug end)
        assertEquals(0, new BigDecimal("1.550000").compareTo(accrued("")));
        assertEquals(0, new BigDecimal("1.550000").compareTo(accrued(",\"endOfMonth\":false")));
        assertEquals(0, new BigDecimal("1.524590").compareTo(accrued(",\"endOfMonth\":true")));
    }
}