package vn.rikkei.helpdesk.ai;

import java.util.List;

public record TriageResponse(String category, String priority, List<ArticleSuggestion> articles,
                             String replyDraft, boolean needsReview, String model) {

    public TriageResponse {
        articles = List.copyOf(articles);
    }

    public record ArticleSuggestion(Long id, String title) {
    }
}
