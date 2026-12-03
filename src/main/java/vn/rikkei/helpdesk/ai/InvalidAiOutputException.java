package vn.rikkei.helpdesk.ai;

/** Chỉ dùng nội bộ; không đưa phản hồi thô của LLM vào lỗi HTTP. */
class InvalidAiOutputException extends RuntimeException {
}
