package vn.rikkei.helpdesk.ai;

import org.springframework.stereotype.Component;

@Component
public class RetryDelay {

    public void pause(long milliseconds) {
        try {
            Thread.sleep(milliseconds);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw LlmClient.unavailable();
        }
    }
}
