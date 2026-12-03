package vn.rikkei.helpdesk.ai;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;
import vn.rikkei.helpdesk.article.Article;

@Component
public class AiOutputParser {

    private static final Set<String> CATEGORIES = Set.of("ACCOUNT", "BILLING", "TECHNICAL", "SHIPPING");
    private static final Set<String> PRIORITIES = Set.of("LOW", "MEDIUM", "HIGH", "URGENT");
    private final ObjectMapper objectMapper;

    public AiOutputParser(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public TriageResponse parse(String responseBody, List<Article> articles, String model) {
        JsonNode envelope = strictJson(responseBody);
        JsonNode content = envelope.path("choices").path(0).path("message").path("content");
        if (!content.isTextual()) {
            throw new InvalidAiOutputException();
        }
        JsonNode output = extractObject(content.textValue());
        String category = allowedValue(output.path("category"), CATEGORIES);
        String priority = allowedValue(output.path("priority"), PRIORITIES);
        Map<Long, String> titles = new LinkedHashMap<>();
        articles.forEach(article -> titles.put(article.getId(), article.getTitle()));

        List<TriageResponse.ArticleSuggestion> suggestions = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        JsonNode ids = output.path("articleIds");
        if (ids.isArray()) {
            for (JsonNode id : ids) {
                if (!id.isIntegralNumber() || !id.canConvertToLong()) {
                    continue;
                }
                long value = id.longValue();
                if (titles.containsKey(value) && seen.add(value)) {
                    suggestions.add(new TriageResponse.ArticleSuggestion(value, titles.get(value)));
                    if (suggestions.size() == 3) {
                        break;
                    }
                }
            }
        }

        JsonNode draftNode = output.path("replyDraft");
        String draft = draftNode.isTextual() ? draftNode.textValue().strip() : "";
        if (draft.codePointCount(0, draft.length()) > 1000) {
            draft = draft.substring(0, draft.offsetByCodePoints(0, 1000));
        }
        return new TriageResponse(category, priority, suggestions, draft,
                category == null || priority == null, model);
    }

    private String allowedValue(JsonNode node, Set<String> allowed) {
        if (!node.isTextual()) {
            return null;
        }
        String value = node.textValue().strip().toUpperCase(Locale.ROOT);
        return allowed.contains(value) ? value : null;
    }

    private JsonNode strictJson(String json) {
        try {
            JsonNode node = objectMapper.reader()
                    .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readTree(json);
            if (node == null) {
                throw new InvalidAiOutputException();
            }
            return node;
        } catch (JsonProcessingException | IllegalArgumentException ex) {
            throw new InvalidAiOutputException();
        }
    }

    private JsonNode extractObject(String content) {
        String trimmed = content.strip();
        if (trimmed.startsWith("```") && trimmed.indexOf('\n') >= 0) {
            trimmed = trimmed.substring(trimmed.indexOf('\n') + 1).strip();
        }
        // Một mảng JSON không phải đối tượng triage, kể cả khi nó chứa object.
        if (trimmed.startsWith("[")) {
            throw new InvalidAiOutputException();
        }
        for (int start = content.indexOf('{'); start >= 0; start = content.indexOf('{', start + 1)) {
            int depth = 0;
            boolean inString = false;
            boolean escaped = false;
            for (int i = start; i < content.length(); i++) {
                char current = content.charAt(i);
                if (inString) {
                    if (escaped) {
                        escaped = false;
                    } else if (current == '\\') {
                        escaped = true;
                    } else if (current == '"') {
                        inString = false;
                    }
                } else if (current == '"') {
                    inString = true;
                } else if (current == '{') {
                    depth++;
                } else if (current == '}' && --depth == 0) {
                    try {
                        JsonNode node = strictJson(content.substring(start, i + 1));
                        if (node.isObject()) {
                            return node;
                        }
                    } catch (InvalidAiOutputException ex) {
                        // Dấu ngoặc trong lời dẫn không được che mất JSON hợp lệ phía sau.
                    }
                    start = i;
                    break;
                }
            }
            if (depth > 0) {
                // Không quét lại từng ngoặc lồng nhau: JSON hỏng dài vẫn xử lý tuyến tính.
                throw new InvalidAiOutputException();
            }
        }
        throw new InvalidAiOutputException();
    }
}
