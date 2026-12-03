package vn.rikkei.helpdesk.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class FakeLlmServer implements AutoCloseable {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final HttpServer server;
    private final ExecutorService executor = Executors.newCachedThreadPool(task -> {
        Thread thread = new Thread(task, "fake-llm");
        thread.setDaemon(true);
        return thread;
    });
    private final Queue<Reply> replies = new ConcurrentLinkedQueue<>();
    private final List<Request> requests = new CopyOnWriteArrayList<>();

    FakeLlmServer() {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/v1/chat/completions", this::handle);
            server.setExecutor(executor);
            server.start();
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/v1/";
    }

    void content(String content) {
        raw(200, envelope(content), null, 0, false);
    }

    String envelope(String content) {
        try {
            return objectMapper.writeValueAsString(Map.of("choices",
                    List.of(Map.of("message", Map.of("content", content)))));
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    void raw(int status, String body, String retryAfter, long delayMillis, boolean delayAfterHeaders) {
        replies.add(new Reply(status, body, retryAfter, delayMillis, delayAfterHeaders));
    }

    List<Request> requests() {
        return List.copyOf(requests);
    }

    void reset() {
        replies.clear();
        requests.clear();
    }

    private void handle(HttpExchange exchange) throws IOException {
        try {
            JsonNode body = objectMapper.readTree(exchange.getRequestBody());
            requests.add(new Request(exchange.getRequestMethod(), exchange.getRequestURI().getPath(),
                    exchange.getRequestHeaders().getFirst("Authorization"),
                    exchange.getRequestHeaders().getFirst("Content-Type"), body));
            Reply reply = replies.poll();
            if (reply == null) {
                reply = new Reply(500, "Unexpected extra request", null, 0, false);
            }
            if (reply.retryAfter() != null) {
                exchange.getResponseHeaders().set("Retry-After", reply.retryAfter());
            }
            exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
            byte[] bytes = reply.body().getBytes(StandardCharsets.UTF_8);
            if (!reply.delayAfterHeaders()) {
                Thread.sleep(reply.delayMillis());
            }
            exchange.sendResponseHeaders(reply.status(), bytes.length);
            if (reply.delayAfterHeaders()) {
                Thread.sleep(reply.delayMillis());
            }
            exchange.getResponseBody().write(bytes);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (IOException ex) {
            // Bên gọi ngắt kết nối khi kiểm tra quá thời gian chờ.
        } finally {
            exchange.close();
        }
    }

    @Override
    public void close() {
        server.stop(0);
        executor.shutdownNow();
    }

    record Request(String method, String path, String authorization, String contentType, JsonNode body) {
    }

    private record Reply(int status, String body, String retryAfter, long delayMillis, boolean delayAfterHeaders) {
    }
}
