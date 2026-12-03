package vn.rikkei.helpdesk.ticket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@Import(TicketApiTest.FixedTimeConfiguration.class)
class TicketApiTest {

    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 3, 12, 0);

    @Autowired
    private MockMvc mvc;

    @Autowired
    private TicketRepository ticketRepository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private ObjectMapper objectMapper;

    @BeforeEach
    void isolateFixtures() {
        ticketRepository.deleteAll();
        ticketRepository.flush();
    }

    @Test
    void searchOrdersByCreatedAtThenIdDescending() throws Exception {
        Ticket older = ticket("Older", "LOW", "OPEN", NOW.minusHours(10));
        Ticket firstNew = ticket("First new", "HIGH", "OPEN", NOW.minusHours(1));
        Ticket lastNew = ticket("Last new", "URGENT", "OPEN", NOW.minusHours(1));

        mvc.perform(get("/api/tickets"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.content[0].id").value(lastNew.getId()))
                .andExpect(jsonPath("$.content[1].id").value(firstNew.getId()))
                .andExpect(jsonPath("$.content[2].id").value(older.getId()));
    }

    @Test
    void openTicketCannotBeClosedDirectly() throws Exception {
        Ticket ticket = ticket("Open", "HIGH", "OPEN", NOW.minusHours(1));

        mvc.perform(patch("/api/tickets/{id}/status", ticket.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"CLOSED\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("INVALID_TRANSITION"));
        assertThat(ticketRepository.findById(ticket.getId()).orElseThrow().getStatus()).isEqualTo("OPEN");
    }

    @Test
    void resolvingTicketSetsResolvedAt() throws Exception {
        Ticket ticket = ticket("In progress", "HIGH", "IN_PROGRESS", NOW.minusHours(1));

        mvc.perform(patch("/api/tickets/{id}/status", ticket.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"RESOLVED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RESOLVED"))
                .andExpect(jsonPath("$.resolvedAt").isNotEmpty());
        assertThat(ticketRepository.findById(ticket.getId()).orElseThrow().getResolvedAt()).isEqualTo(NOW);
    }

    @Test
    void searchFiltersAndPaginatesWithoutChangingOrder() throws Exception {
        ticket("Excluded status", "HIGH", "RESOLVED", NOW);
        ticket("Excluded priority", "LOW", "OPEN", NOW);
        Ticket older = ticket("Older matching", "HIGH", "OPEN", NOW.minusHours(2));
        ticket("Newer matching", "HIGH", "OPEN", NOW.minusHours(1));

        mvc.perform(get("/api/tickets")
                        .param("status", "OPEN").param("priority", "HIGH")
                        .param("page", "1").param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(1))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value(older.getId()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"?page=-1", "?size=0", "?size=51", "?page=text", "?status=UNKNOWN", "?priority=UNKNOWN"})
    void searchRejectsInvalidParameters(String query) throws Exception {
        mvc.perform(get("/api/tickets" + query))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"))
                .andExpect(jsonPath("$.path").value("/api/tickets"))
                .andExpect(jsonPath("$.timestamp").isNotEmpty())
                .andExpect(jsonPath("$.details").isArray());
    }

    @ParameterizedTest
    @CsvSource({"OPEN,IN_PROGRESS", "IN_PROGRESS,RESOLVED", "RESOLVED,CLOSED", "RESOLVED,IN_PROGRESS"})
    void validStatusTransitionsSucceed(String before, String after) throws Exception {
        Ticket ticket = ticket("Transition", "HIGH", before, NOW.minusHours(2));
        LocalDateTime previousResolvedAt = ticket.getResolvedAt();

        mvc.perform(patch("/api/tickets/{id}/status", ticket.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("status", after))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(after));

        entityManager.flush();
        entityManager.clear();
        Ticket saved = ticketRepository.findById(ticket.getId()).orElseThrow();
        if (after.equals("RESOLVED")) {
            assertThat(saved.getResolvedAt()).isEqualTo(NOW);
        } else if (after.equals("IN_PROGRESS")) {
            assertThat(saved.getResolvedAt()).isNull();
        } else {
            assertThat(saved.getResolvedAt()).isEqualTo(previousResolvedAt);
        }
    }

    @ParameterizedTest
    @CsvSource({
            "OPEN,OPEN", "OPEN,RESOLVED", "OPEN,CLOSED",
            "IN_PROGRESS,OPEN", "IN_PROGRESS,IN_PROGRESS", "IN_PROGRESS,CLOSED",
            "RESOLVED,OPEN", "RESOLVED,RESOLVED",
            "CLOSED,OPEN", "CLOSED,IN_PROGRESS", "CLOSED,RESOLVED", "CLOSED,CLOSED"
    })
    void invalidStatusTransitionsLeaveTicketUnchanged(String before, String after) throws Exception {
        Ticket ticket = ticket("Invalid transition", "HIGH", before, NOW.minusHours(2));
        LocalDateTime resolvedAt = ticket.getResolvedAt();

        mvc.perform(patch("/api/tickets/{id}/status", ticket.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("status", after))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("INVALID_TRANSITION"));
        assertThat(ticket.getStatus()).isEqualTo(before);
        assertThat(ticket.getResolvedAt()).isEqualTo(resolvedAt);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"status\":null}", "{\"status\":\"\"}", "{\"status\":\"UNKNOWN\"}"})
    void statusRequiresAValidValue(String body) throws Exception {
        Ticket ticket = ticket("Invalid status body", "HIGH", "OPEN", NOW.minusHours(1));
        mvc.perform(patch("/api/tickets/{id}/status", ticket.getId())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.details[0].field").value("status"));
    }

    @Test
    void assignOpenTicketNormalizesEmailAndPersistsChanges() throws Exception {
        Ticket ticket = ticket("Assign me", "HIGH", "OPEN", NOW.minusHours(1));

        mvc.perform(post("/api/tickets/{id}/assign", ticket.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assignee\":\"CS5@HelpDesk.VN\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(ticket.getId()))
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.assignee").value("cs5@helpdesk.vn"))
                .andExpect(jsonPath("$.subject").value("Assign me"))
                .andExpect(jsonPath("$.resolvedAt").isEmpty());

        entityManager.flush();
        entityManager.clear();
        mvc.perform(get("/api/tickets/{id}", ticket.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.assignee").value("cs5@helpdesk.vn"))
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"));
    }

    @Test
    void reassignInProgressTicketKeepsItsStatus() throws Exception {
        Ticket ticket = ticket("Reassign", "LOW", "IN_PROGRESS", NOW.minusHours(1));
        ticket.setAssignee("old@helpdesk.vn");

        mvc.perform(post("/api/tickets/{id}/assign", ticket.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assignee\":\"NEW@helpdesk.vn\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.assignee").value("new@helpdesk.vn"))
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"assignee\":null}", "{\"assignee\":\"\"}",
            "{\"assignee\":\"   \"}", "{\"assignee\":\"not-an-email\"}"})
    void assignRejectsMissingOrInvalidEmail(String body) throws Exception {
        Ticket ticket = ticket("Bad assignee", "HIGH", "OPEN", NOW.minusHours(1));

        mvc.perform(post("/api/tickets/{id}/assign", ticket.getId())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.details[0].field").value("assignee"));
        assertThat(ticket.getAssignee()).isNull();
        assertThat(ticket.getStatus()).isEqualTo("OPEN");
    }

    @Test
    void assignRejectsEmailLongerThanDatabaseColumn() throws Exception {
        Ticket ticket = ticket("Long email", "HIGH", "OPEN", NOW.minusHours(1));
        String email = "a".repeat(60) + "@" + "b".repeat(60) + "." + "c".repeat(30) + ".com";

        mvc.perform(post("/api/tickets/{id}/assign", ticket.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("assignee", email))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"RESOLVED", "CLOSED"})
    void assignRejectsTerminalStates(String state) throws Exception {
        Ticket ticket = ticket("Cannot assign", "HIGH", state, NOW.minusHours(1));
        ticket.setAssignee("original@helpdesk.vn");

        mvc.perform(post("/api/tickets/{id}/assign", ticket.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assignee\":\"new@helpdesk.vn\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("INVALID_STATE"));
        assertThat(ticket.getAssignee()).isEqualTo("original@helpdesk.vn");
        assertThat(ticket.getStatus()).isEqualTo(state);
    }

    @Test
    void assignMissingTicketReturnsNotFound() throws Exception {
        mvc.perform(post("/api/tickets/{id}/assign", Long.MAX_VALUE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assignee\":\"cs5@helpdesk.vn\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));
    }

    @Test
    void assignMalformedJsonReturnsBadRequest() throws Exception {
        Ticket ticket = ticket("Malformed JSON", "LOW", "OPEN", NOW.minusHours(1));
        mvc.perform(post("/api/tickets/{id}/assign", ticket.getId())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"assignee\":"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"));
    }

    @Test
    void assignInvalidIdTypeReturnsBadRequest() throws Exception {
        mvc.perform(post("/api/tickets/not-a-number/assign")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assignee\":\"cs5@helpdesk.vn\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"));
    }

    @ParameterizedTest
    @CsvSource({"URGENT,4", "HIGH,24", "MEDIUM,72", "LOW,168"})
    void slaUsesFlooredHoursAndStrictBoundaryForEveryPriority(String priority, long slaHours) throws Exception {
        ticket("Exactly at SLA", priority, "OPEN", NOW.minusHours(slaHours));
        ticket("Less than next whole hour", priority, "IN_PROGRESS", NOW.minusHours(slaHours + 1).plusSeconds(1));
        ticket("Future ticket", priority, "OPEN", NOW.plusHours(1));
        Ticket overdue = ticket("First overdue hour", priority, "OPEN", NOW.minusHours(slaHours + 1));

        mvc.perform(get("/api/tickets/sla-breaches"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(overdue.getId()))
                .andExpect(jsonPath("$[0].subject").value("First overdue hour"))
                .andExpect(jsonPath("$[0].priority").value(priority))
                .andExpect(jsonPath("$[0].status").value("OPEN"))
                .andExpect(jsonPath("$[0].createdAt").value(overdue.getCreatedAt().toString() + ":00"))
                .andExpect(jsonPath("$[0].hoursOpen").value((int) slaHours + 1))
                .andExpect(jsonPath("$[0].slaHours").value((int) slaHours));
    }

    @Test
    void slaOrdersByOverdueHoursDescendingThenIdAscending() throws Exception {
        Ticket firstTie = ticket("High tie first", "HIGH", "OPEN", NOW.minusHours(27));
        Ticket secondTie = ticket("Urgent tie second", "URGENT", "IN_PROGRESS", NOW.minusHours(7));
        Ticket lessOverdue = ticket("Low two hours overdue", "LOW", "OPEN", NOW.minusHours(170));
        Ticket mostOverdue = ticket("Medium four hours overdue", "MEDIUM", "IN_PROGRESS", NOW.minusHours(76));

        mvc.perform(get("/api/tickets/sla-breaches"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$[0].id").value(mostOverdue.getId()))
                .andExpect(jsonPath("$[1].id").value(firstTie.getId()))
                .andExpect(jsonPath("$[2].id").value(secondTie.getId()))
                .andExpect(jsonPath("$[3].id").value(lessOverdue.getId()));
    }

    @Test
    void slaExcludesResolvedAndClosedTicketsRegardlessOfAge() throws Exception {
        ticket("Resolved", "URGENT", "RESOLVED", NOW.minusHours(1000));
        ticket("Closed", "URGENT", "CLOSED", NOW.minusHours(1000));

        mvc.perform(get("/api/tickets/sla-breaches"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void slaReturnsEmptyArrayForEmptyDatabase() throws Exception {
        mvc.perform(get("/api/tickets/sla-breaches"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void statsCountsAllStatesAndPriorities() throws Exception {
        ticket("One", "LOW", "OPEN", NOW.minusHours(1));
        ticket("Two", "LOW", "OPEN", NOW.minusHours(1));
        ticket("Three", "URGENT", "IN_PROGRESS", NOW.minusHours(1));
        ticket("Four", "HIGH", "RESOLVED", NOW.minusHours(1));
        ticket("Five", "MEDIUM", "CLOSED", NOW.minusHours(1));
        ticket("Six", "HIGH", "OPEN", NOW.minusHours(1));

        mvc.perform(get("/api/tickets/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(6))
                .andExpect(jsonPath("$.byStatus.length()").value(4))
                .andExpect(jsonPath("$.byStatus.OPEN").value(3))
                .andExpect(jsonPath("$.byStatus.IN_PROGRESS").value(1))
                .andExpect(jsonPath("$.byStatus.RESOLVED").value(1))
                .andExpect(jsonPath("$.byStatus.CLOSED").value(1))
                .andExpect(jsonPath("$.byPriority.length()").value(4))
                .andExpect(jsonPath("$.byPriority.LOW").value(2))
                .andExpect(jsonPath("$.byPriority.MEDIUM").value(1))
                .andExpect(jsonPath("$.byPriority.HIGH").value(2))
                .andExpect(jsonPath("$.byPriority.URGENT").value(1));
    }

    @Test
    void statsIncludesZeroCountsForMissingGroups() throws Exception {
        ticket("Only high open", "HIGH", "OPEN", NOW.minusHours(1));

        mvc.perform(get("/api/tickets/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.byStatus.OPEN").value(1))
                .andExpect(jsonPath("$.byStatus.IN_PROGRESS").value(0))
                .andExpect(jsonPath("$.byStatus.RESOLVED").value(0))
                .andExpect(jsonPath("$.byStatus.CLOSED").value(0))
                .andExpect(jsonPath("$.byPriority.LOW").value(0))
                .andExpect(jsonPath("$.byPriority.MEDIUM").value(0))
                .andExpect(jsonPath("$.byPriority.HIGH").value(1))
                .andExpect(jsonPath("$.byPriority.URGENT").value(0));
    }

    @Test
    void statsReturnsAllGroupsWhenDatabaseIsEmpty() throws Exception {
        String response = mvc.perform(get("/api/tickets/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(0))
                .andReturn().getResponse().getContentAsString();
        JsonNode stats = objectMapper.readTree(response);
        assertThat(stats.path("byStatus").size()).isEqualTo(4);
        assertThat(stats.path("byPriority").size()).isEqualTo(4);
        stats.path("byStatus").forEach(count -> assertThat(count.asLong()).isZero());
        stats.path("byPriority").forEach(count -> assertThat(count.asLong()).isZero());
    }

    @Test
    void existingCreateApiKeepsItsContract() throws Exception {
        mvc.perform(post("/api/tickets")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "customerEmail", "Customer@Example.COM", "subject", " New ticket ", "body", " Body "))))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.customerEmail").value("customer@example.com"))
                .andExpect(jsonPath("$.subject").value("New ticket"))
                .andExpect(jsonPath("$.body").value("Body"))
                .andExpect(jsonPath("$.priority").value("MEDIUM"))
                .andExpect(jsonPath("$.status").value("OPEN"));
    }

    @Test
    void existingArticleApiStillWorks() throws Exception {
        mvc.perform(get("/api/articles").param("category", "billing"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].category").value("BILLING"));
    }

    private Ticket ticket(String subject, String priority, String status, LocalDateTime createdAt) {
        Ticket ticket = new Ticket();
        ticket.setCustomerEmail("customer@example.com");
        ticket.setSubject(subject);
        ticket.setBody("Test ticket body");
        ticket.setPriority(priority);
        ticket.setStatus(status);
        ticket.setCreatedAt(createdAt);
        if (status.equals("RESOLVED") || status.equals("CLOSED")) {
            ticket.setResolvedAt(NOW.minusMinutes(30));
        }
        return ticketRepository.saveAndFlush(ticket);
    }

    @TestConfiguration
    static class FixedTimeConfiguration {

        @Bean
        @Primary
        Clock testClock() {
            return Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
        }
    }
}
