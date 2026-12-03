package vn.rikkei.helpdesk.ticket;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.rikkei.helpdesk.common.BadRequestException;
import vn.rikkei.helpdesk.common.BusinessException;
import vn.rikkei.helpdesk.common.PageResponse;
import vn.rikkei.helpdesk.common.ResourceNotFoundException;

@Service
@Transactional
public class TicketService {

    /** Các bước chuyển trạng thái được phép. */
    static final Map<String, List<String>> CHUYEN = Map.of(
            "OPEN", List.of("IN_PROGRESS"),
            "IN_PROGRESS", List.of("RESOLVED"),
            "RESOLVED", List.of("CLOSED", "IN_PROGRESS"),
            "CLOSED", List.of());

    private static final List<String> PRIORITIES = List.of("LOW", "MEDIUM", "HIGH", "URGENT");
    private static final Map<String, Long> SLA_HOURS = Map.of(
            "URGENT", 4L, "HIGH", 24L, "MEDIUM", 72L, "LOW", 168L);

    private final TicketRepository ticketRepository;
    private final Clock clock;

    public TicketService(TicketRepository ticketRepository, Clock clock) {
        this.ticketRepository = ticketRepository;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public PageResponse<TicketResponse> search(String status, String priority, int page, int size) {
        if (page < 0 || size < 1 || size > 50) {
            throw new BadRequestException("page phải >= 0, size từ 1 đến 50");
        }
        if (status != null && !CHUYEN.containsKey(status)) {
            throw new BadRequestException("status không hợp lệ");
        }
        if (priority != null && !PRIORITIES.contains(priority)) {
            throw new BadRequestException("priority không hợp lệ");
        }
        PageRequest p = PageRequest.of(page, size, Sort.by("createdAt").descending().and(Sort.by("id").descending()));
        return PageResponse.from(ticketRepository.search(status, priority, p).map(TicketResponse::from));
    }

    @Transactional(readOnly = true)
    public TicketResponse getById(Long id) {
        return TicketResponse.from(tim(id));
    }

    public TicketResponse create(CreateTicketRequest req) {
        Ticket t = new Ticket();
        t.setCustomerEmail(req.customerEmail().trim().toLowerCase());
        t.setSubject(req.subject().trim());
        t.setBody(req.body().trim());
        t.setPriority(req.priority() == null ? "MEDIUM" : req.priority());
        t.setStatus("OPEN");
        t.setCreatedAt(LocalDateTime.now(clock).withNano(0));
        return TicketResponse.from(ticketRepository.save(t));
    }

    public TicketResponse changeStatus(Long id, String moi) {
        Ticket t = tim(id);
        if (!CHUYEN.get(t.getStatus()).contains(moi)) {
            throw new BusinessException(HttpStatus.CONFLICT, "INVALID_TRANSITION",
                    "Không chuyển được từ " + t.getStatus() + " sang " + moi);
        }
        t.setStatus(moi);
        if (moi.equals("RESOLVED")) {
            t.setResolvedAt(LocalDateTime.now(clock).withNano(0));
        }
        if (moi.equals("IN_PROGRESS")) {
            t.setResolvedAt(null);
        }
        return TicketResponse.from(t);
    }

    public TicketResponse assign(Long id, AssignTicketRequest req) {
        Ticket t = tim(id);
        if (!List.of("OPEN", "IN_PROGRESS").contains(t.getStatus())) {
            throw new BusinessException(HttpStatus.CONFLICT, "INVALID_STATE",
                    "Chỉ phân công yêu cầu đang OPEN hoặc IN_PROGRESS");
        }
        t.setAssignee(req.assignee().trim().toLowerCase(Locale.ROOT));
        if (t.getStatus().equals("OPEN")) {
            t.setStatus("IN_PROGRESS");
        }
        return TicketResponse.from(t);
    }

    @Transactional(readOnly = true)
    public List<SlaBreachResponse> slaBreaches() {
        LocalDateTime now = LocalDateTime.now(clock);
        return ticketRepository.findByStatusIn(List.of("OPEN", "IN_PROGRESS")).stream()
                .map(t -> new SlaBreachResponse(t.getId(), t.getSubject(), t.getPriority(), t.getStatus(),
                        t.getCreatedAt(), Duration.between(t.getCreatedAt(), now).toHours(),
                        SLA_HOURS.get(t.getPriority())))
                .filter(t -> t.hoursOpen() > t.slaHours())
                .sorted(Comparator.comparingLong((SlaBreachResponse t) -> t.hoursOpen() - t.slaHours())
                        .reversed().thenComparing(SlaBreachResponse::id))
                .toList();
    }

    @Transactional(readOnly = true)
    public TicketStatsResponse stats() {
        Map<String, Long> byStatus = new LinkedHashMap<>();
        List.of("OPEN", "IN_PROGRESS", "RESOLVED", "CLOSED").forEach(s -> byStatus.put(s, 0L));
        Map<String, Long> byPriority = new LinkedHashMap<>();
        PRIORITIES.forEach(p -> byPriority.put(p, 0L));

        List<Ticket> tickets = ticketRepository.findAll();
        for (Ticket t : tickets) {
            byStatus.computeIfPresent(t.getStatus(), (key, count) -> count + 1);
            byPriority.computeIfPresent(t.getPriority(), (key, count) -> count + 1);
        }
        return new TicketStatsResponse(tickets.size(), byStatus, byPriority);
    }

    Ticket tim(Long id) {
        return ticketRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy yêu cầu hỗ trợ id=" + id));
    }
}
