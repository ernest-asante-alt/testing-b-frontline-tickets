package com.frontline.tickets;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.endsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class TicketClaimApiTest {

    @Autowired
    private MockMvc mockMvc;

    private static final String EVENT_1_CLAIM =
            "{\"ticketTypeId\":2,\"buyerName\":\"Ama Mensah\",\"buyerEmail\":\"ama@example.com\"}";

    @Test
    void claimsATicketAndRecordsClaimHistory() throws Exception {
        mockMvc.perform(post("/api/events/1/claims")
                        .header("Idempotency-Key", "claim-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(EVENT_1_CLAIM))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", endsWith("/api/events/1/claims/1")))
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.ticketCode").value("FLT-1-0001"))
                .andExpect(jsonPath("$.ticketTypeName").value("Early bird"))
                .andExpect(jsonPath("$.unitPrice").value(100.00))
                .andExpect(jsonPath("$.buyerName").value("Ama Mensah"));

        mockMvc.perform(get("/api/events/1/claims"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].idempotencyKey").value("claim-001"));

        mockMvc.perform(get("/api/events/1/claims/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ticketCode").value("FLT-1-0001"));
    }

    @Test
    void retriedClaimReturnsOriginalTicketWithoutCreatingDuplicate() throws Exception {
        mockMvc.perform(post("/api/events/1/claims")
                        .header("Idempotency-Key", "retry-key-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(EVENT_1_CLAIM))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(1));

        mockMvc.perform(post("/api/events/1/claims")
                        .header("Idempotency-Key", "retry-key-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(EVENT_1_CLAIM))
                .andExpect(status().isOk())
                .andExpect(header().string("Location", endsWith("/api/events/1/claims/1")))
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.ticketCode").value("FLT-1-0001"));

        mockMvc.perform(get("/api/events/1/claims"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void refusesWhenSoldOutAndAllowsLastTicketRetry() throws Exception {
        for (int i = 1; i <= 5; i++) {
            String body = String.format(
                    "{\"ticketTypeId\":3,\"buyerName\":\"Buyer %d\",\"buyerEmail\":\"buyer%d@example.com\"}", i, i);
            mockMvc.perform(post("/api/events/2/claims")
                            .header("Idempotency-Key", "ev2-key-" + i)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isCreated());
        }

        // Retrying the 5th (last) ticket claim must still succeed safely
        String fifthBody = "{\"ticketTypeId\":3,\"buyerName\":\"Buyer 5\",\"buyerEmail\":\"buyer5@example.com\"}";
        mockMvc.perform(post("/api/events/2/claims")
                        .header("Idempotency-Key", "ev2-key-5")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(fifthBody))
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.id").value(5));

        // A new 6th buyer must get 409 Conflict
        String sixthBody = "{\"ticketTypeId\":3,\"buyerName\":\"Buyer 6\",\"buyerEmail\":\"buyer6@example.com\"}";
        mockMvc.perform(post("/api/events/2/claims")
                        .header("Idempotency-Key", "ev2-key-6")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(sixthBody))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("Conflict"));

        mockMvc.perform(get("/api/events/2/availability"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalClaimed").value(5))
                .andExpect(jsonPath("$.totalRemaining").value(0))
                .andExpect(jsonPath("$.soldOut").value(true));
    }

    @Test
    void returns409WhenIdempotencyKeyIsReusedWithDifferentPayload() throws Exception {
        mockMvc.perform(post("/api/events/1/claims")
                        .header("Idempotency-Key", "same-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(EVENT_1_CLAIM))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/events/1/claims")
                        .header("Idempotency-Key", "same-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ticketTypeId\":2,\"buyerName\":\"Different Person\",\"buyerEmail\":\"diff@example.com\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));
    }

    @Test
    void returns404ForUnknownResources() throws Exception {
        mockMvc.perform(post("/api/events/99/claims")
                        .header("Idempotency-Key", "k-404-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(EVENT_1_CLAIM))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));

        // Ticket type 3 belongs to event 2, not event 1
        mockMvc.perform(post("/api/events/1/claims")
                        .header("Idempotency-Key", "k-404-2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ticketTypeId\":3,\"buyerName\":\"Ama\",\"buyerEmail\":\"ama@example.com\"}"))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/events/1/claims/999"))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/events/99/availability"))
                .andExpect(status().isNotFound());
    }

    @Test
    void returns400WithFieldDetailsForInvalidRequests() throws Exception {
        mockMvc.perform(post("/api/events/1/claims")
                        .header("Idempotency-Key", "k-400-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"buyerName\":\"\",\"buyerEmail\":\"not-an-email\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.fields.ticketTypeId").exists())
                .andExpect(jsonPath("$.fields.buyerName").exists())
                .andExpect(jsonPath("$.fields.buyerEmail").exists());

        // Missing Idempotency-Key header
        mockMvc.perform(post("/api/events/1/claims")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(EVENT_1_CLAIM))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields['Idempotency-Key']").exists());

        // Blank Idempotency-Key header
        mockMvc.perform(post("/api/events/1/claims")
                        .header("Idempotency-Key", "   ")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(EVENT_1_CLAIM))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields['Idempotency-Key']").exists());

        // Malformed JSON
        mockMvc.perform(post("/api/events/1/claims")
                        .header("Idempotency-Key", "k-400-2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{bad json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }
}
