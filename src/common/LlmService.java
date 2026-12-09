package common;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Dịch vụ gọi API mô hình ngôn ngữ lớn (LLM) thực qua {@link HttpClient} và {@link Gson}
 * cho chức năng Trợ lý AI trong chat (U11h).
 *
 * <p>Tương thích chuẩn OpenAI Chat Completions API (hỗ trợ trực tiếp cả Gemini OpenAI-compatible endpoint
 * lẫn OpenAI endpoint theo cấu hình {@code llm.api.url}, {@code llm.api.key}, {@code llm.model}
 * trong {@code config.properties}).
 *
 * <p><b>Lưu ý Swing:</b> Luôn gọi từ {@code SwingWorker} hoặc luồng nền để không làm treo giao diện.
 */
public final class LlmService {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(15);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(45);
    private static final int MAX_CONTEXT_MESSAGES = 12;

    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .connectTimeout(CONNECT_TIMEOUT)
            .build();

    private static final Gson GSON = new Gson();

    private LlmService() {
        // Utility class
    }

    /**
     * Gợi ý 4–5 câu phản hồi nhanh tự nhiên, sát ngữ cảnh dựa trên các tin nhắn gần nhất trong cuộc trò chuyện.
     *
     * @param recentMessages danh sách các tin nhắn gần nhất (nên truyền theo thứ tự thời gian, ví dụ {@code "An: Chào cậu"}).
     *                       Nếu rỗng hoặc {@code null}, AI sẽ gợi ý các câu mở đầu hội thoại lịch sự.
     * @return danh sách các câu gợi ý phản hồi bằng tiếng Việt (hoặc theo ngôn ngữ hội thoại).
     * @throws IOException           nếu lỗi mạng, timeout, API trả về mã lỗi hoặc không đọc được phản hồi.
     * @throws IllegalStateException nếu chưa cấu hình {@code llm.api.url} / {@code llm.api.key} trong {@code config.properties}.
     */
    public static List<String> suggestReplies(List<String> recentMessages) throws IOException {
        String systemPrompt = "Bạn là trợ lý soạn tin nhắn thông minh trong ứng dụng chat ChatConnect. "
                + "Hãy gợi ý đúng 5 câu trả lời ngắn gọn, tự nhiên, lịch sự và sát ngữ cảnh cuộc trò chuyện. "
                + "Ưu tiên sử dụng cùng ngôn ngữ với cuộc hội thoại (mặc định là tiếng Việt). "
                + "CHỈ trả về một mảng JSON hợp lệ gồm các chuỗi (ví dụ: [\"Câu 1\", \"Câu 2\", ...]), "
                + "KHÔNG thêm lời giải thích, KHÔNG thêm markdown thừa.";

        StringBuilder userPrompt = new StringBuilder();
        if (recentMessages == null || recentMessages.isEmpty()) {
            userPrompt.append("Cuộc trò chuyện chưa có tin nhắn nào. ")
                    .append("Hãy gợi ý 5 câu chào hỏi / mở đầu cuộc trò chuyện tự nhiên bằng tiếng Việt.");
        } else {
            userPrompt.append("Dưới đây là các tin nhắn gần nhất trong cuộc trò chuyện:\n");
            int start = Math.max(0, recentMessages.size() - MAX_CONTEXT_MESSAGES);
            for (int i = start; i < recentMessages.size(); i++) {
                String msg = recentMessages.get(i);
                if (msg != null && !msg.isBlank()) {
                    userPrompt.append("- ").append(msg.trim()).append('\n');
                }
            }
            userPrompt.append("\nHãy đề xuất 5 câu phản hồi phù hợp nhất để người dùng chọn gửi tiếp theo.");
        }

        String rawContent = callChatCompletions(systemPrompt, userPrompt.toString(), 0.7);
        List<String> suggestions = parseReplyList(rawContent);
        if (suggestions.isEmpty()) {
            throw new IOException("LLM không trả về câu gợi ý hợp lệ.");
        }
        return suggestions;
    }

    /**
     * Viết lại hoặc tinh chỉnh tin nhắn nháp theo phong cách (tone) người dùng chọn.
     *
     * @param draft nội dung bản nháp người dùng muốn chỉnh sửa (không được rỗng).
     * @param tone  phong cách viết mong muốn (ví dụ: {@code "Trang trọng & Chuyên nghiệp (Formal)"},
     *              {@code "Thân thiện & Ấm áp (Friendly)"}, {@code "Ngắn gọn & Súc tích (Concise)"},
     *              {@code "Sửa chính tả & Chuẩn hóa ngữ pháp (Grammar)"}).
     * @return nội dung tin nhắn đã được AI viết lại, sẵn sàng chèn vào khung nhập chat.
     * @throws IOException              nếu lỗi mạng, timeout hoặc lỗi từ LLM API.
     * @throws IllegalArgumentException nếu {@code draft} rỗng.
     * @throws IllegalStateException    nếu chưa cấu hình {@code llm.*} trong {@code config.properties}.
     */
    public static String rewriteMessage(String draft, String tone) throws IOException {
        if (draft == null || draft.isBlank()) {
            throw new IllegalArgumentException("Nội dung bản nháp cần viết lại không được để trống.");
        }

        String effectiveTone = (tone == null || tone.isBlank())
                ? "Tự nhiên, lịch sự và rõ ràng"
                : tone.trim();

        String systemPrompt = "Bạn là trợ lý biên tập tin nhắn tiếng Việt trong ứng dụng chat ChatConnect. "
                + "Nhiệm vụ của bạn là viết lại tin nhắn người dùng cung cấp theo đúng phong cách yêu cầu, "
                + "giữ nguyên ý chính và ngữ cảnh ban đầu. "
                + "CHỈ trả về đúng nội dung tin nhắn đã viết lại, KHÔNG giải thích, KHÔNG thêm tiêu đề, "
                + "KHÔNG bao quanh bằng dấu ngoặc kép thừa.";

        String userPrompt = "Phong cách yêu cầu: " + effectiveTone + "\n"
                + "Tin nhắn gốc:\n" + draft.trim();

        String rawContent = callChatCompletions(systemPrompt, userPrompt, 0.5);
        String cleaned = stripOuterQuotes(stripCodeFences(rawContent).trim());
        if (cleaned.isEmpty()) {
            throw new IOException("LLM trả về nội dung rỗng khi viết lại tin nhắn.");
        }
        return cleaned;
    }

    /**
     * Gửi HTTP POST tới endpoint OpenAI-compatible Chat Completions và trích xuất chuỗi phản hồi chính.
     */
    private static String callChatCompletions(String systemPrompt, String userPrompt, double temperature)
            throws IOException {
        if (!ConfigManager.isLlmConfigured()) {
            throw new IllegalStateException(
                    "Chưa cấu hình đầy đủ LLM API (llm.api.url, llm.api.key, llm.model) trong config.properties.");
        }

        String apiUrl = ConfigManager.getLlmApiUrl();
        String apiKey = ConfigManager.getLlmApiKey();
        String model = ConfigManager.getLlmModel();

        JsonObject payload = new JsonObject();
        payload.addProperty("model", model);
        payload.addProperty("temperature", temperature);

        JsonArray messages = new JsonArray();
        JsonObject systemMsg = new JsonObject();
        systemMsg.addProperty("role", "system");
        systemMsg.addProperty("content", systemPrompt);
        messages.add(systemMsg);

        JsonObject userMsg = new JsonObject();
        userMsg.addProperty("role", "user");
        userMsg.addProperty("content", userPrompt);
        messages.add(userMsg);

        payload.add("messages", messages);

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(apiUrl))
                .timeout(REQUEST_TIMEOUT)
                .header("Content-Type", "application/json; charset=UTF-8")
                .header("Authorization", "Bearer " + apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(GSON.toJson(payload), StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> response;
        try {
            response = HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Yêu cầu gọi LLM API bị gián đoạn.", e);
        } catch (IOException e) {
            throw new IOException("Không thể kết nối tới LLM API (" + e.getMessage() + "). "
                    + "Vui lòng kiểm tra kết nối mạng và cấu hình llm.api.url.", e);
        }

        int statusCode = response.statusCode();
        String responseBody = response.body() != null ? response.body() : "";

        if (statusCode < 200 || statusCode >= 300) {
            String apiError = extractApiErrorMessage(responseBody);
            throw new IOException("LLM API trả về lỗi HTTP " + statusCode
                    + (apiError != null && !apiError.isBlank() ? ": " + apiError : ""));
        }

        return extractAssistantContent(responseBody);
    }

    /**
     * Trích xuất nội dung {@code choices[0].message.content} từ JSON phản hồi chuẩn OpenAI.
     */
    private static String extractAssistantContent(String responseBody) throws IOException {
        try {
            JsonObject root = JsonParser.parseString(responseBody).getAsJsonObject();
            JsonArray choices = root.getAsJsonArray("choices");
            if (choices == null || choices.isEmpty()) {
                throw new IOException("Phản hồi từ LLM không chứa trường 'choices'.");
            }

            JsonObject firstChoice = choices.get(0).getAsJsonObject();
            JsonObject messageObj = firstChoice.getAsJsonObject("message");
            if (messageObj == null || !messageObj.has("content") || messageObj.get("content").isJsonNull()) {
                throw new IOException("Phản hồi từ LLM không chứa nội dung tin nhắn.");
            }

            return messageObj.get("content").getAsString().trim();
        } catch (JsonParseException | IllegalStateException e) {
            throw new IOException("Không thể phân tích JSON phản hồi từ LLM API.", e);
        }
    }

    /**
     * Cố gắng đọc thông báo lỗi chi tiết từ body JSON của Gemini / OpenAI khi HTTP != 2xx.
     */
    private static String extractApiErrorMessage(String responseBody) {
        if (responseBody == null || responseBody.isBlank()) {
            return null;
        }
        try {
            JsonElement parsed = JsonParser.parseString(responseBody);
            if (parsed.isJsonObject()) {
                JsonObject obj = parsed.getAsJsonObject();
                if (obj.has("error") && obj.get("error").isJsonObject()) {
                    JsonObject err = obj.getAsJsonObject("error");
                    if (err.has("message") && !err.get("message").isJsonNull()) {
                        return err.get("message").getAsString();
                    }
                }
            } else if (parsed.isJsonArray()) {
                JsonArray arr = parsed.getAsJsonArray();
                if (!arr.isEmpty() && arr.get(0).isJsonObject()) {
                    JsonObject first = arr.get(0).getAsJsonObject();
                    if (first.has("error") && first.get("error").isJsonObject()) {
                        JsonObject err = first.getAsJsonObject("error");
                        if (err.has("message") && !err.get("message").isJsonNull()) {
                            return err.get("message").getAsString();
                        }
                    }
                }
            }
        } catch (JsonParseException ignored) {
            // Fallback cắt ngắn chuỗi raw
        }
        String trimmed = responseBody.trim();
        return trimmed.length() > 300 ? trimmed.substring(0, 300) + "..." : trimmed;
    }

    /**
     * Phân tích danh sách câu gợi ý từ chuỗi phản hồi LLM (ưu tiên JSON array, fallback tách dòng).
     */
    private static List<String> parseReplyList(String rawContent) {
        List<String> results = new ArrayList<>();
        if (rawContent == null || rawContent.isBlank()) {
            return results;
        }

        String cleaned = stripCodeFences(rawContent).trim();

        // 1. Thử parse trực tiếp mảng JSON (hoặc đoạn [...] bên trong phản hồi)
        int startIdx = cleaned.indexOf('[');
        int endIdx = cleaned.lastIndexOf(']');
        if (startIdx >= 0 && endIdx > startIdx) {
            String jsonArrayCandidate = cleaned.substring(startIdx, endIdx + 1);
            try {
                JsonElement element = JsonParser.parseString(jsonArrayCandidate);
                if (element.isJsonArray()) {
                    for (JsonElement item : element.getAsJsonArray()) {
                        if (item != null && !item.isJsonNull()) {
                            String text = item.getAsString().trim();
                            if (!text.isEmpty()) {
                                results.add(text);
                            }
                        }
                    }
                    if (!results.isEmpty()) {
                        return results;
                    }
                }
            } catch (JsonParseException | IllegalStateException ignored) {
                // Chuyển sang fallback tách dòng bên dưới
            }
        }

        // 2. Fallback: tách từng dòng có đánh số hoặc gạch đầu dòng
        String[] lines = cleaned.split("\\R");
        for (String line : lines) {
            String item = line.trim()
                    .replaceFirst("^(\\d+[.)]|[-*•])\\s*", "")
                    .trim();
            item = stripOuterQuotes(item);
            if (!item.isEmpty()) {
                results.add(item);
            }
        }
        return results;
    }

    private static String stripCodeFences(String text) {
        if (text == null) {
            return "";
        }
        String trimmed = text.trim();
        if (trimmed.startsWith("```")) {
            int firstNewline = trimmed.indexOf('\n');
            if (firstNewline > 0) {
                trimmed = trimmed.substring(firstNewline + 1);
            }
            if (trimmed.endsWith("```")) {
                trimmed = trimmed.substring(0, trimmed.length() - 3);
            }
        }
        return trimmed.trim();
    }

    private static String stripOuterQuotes(String text) {
        if (text == null || text.length() < 2) {
            return text != null ? text : "";
        }
        char first = text.charAt(0);
        char last = text.charAt(text.length() - 1);
        if ((first == '"' && last == '"') || (first == '\'' && last == '\'')) {
            return text.substring(1, text.length() - 1).trim();
        }
        return text;
    }
}
