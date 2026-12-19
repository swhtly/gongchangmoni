package factory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;

/**
 * 在线 AI 顾问客户端：纯 JDK 11+ 的 java.net.http.HttpClient，调用兼容 OpenAI 的 chat/completions 接口。
 *
 * 安全与降级约定：
 *  - API Key 可以来自界面「AI 顾问」旁的 Key 输入框（只在内存中使用，不写盘、不进日志、不进标题），
 *    也可以来自环境变量 FACTORY_AI_KEY；界面只显示"已就绪/离线"。
 *  - 任何失败（未配置、断网、超时、非 2xx、响应解析失败）都返回 Result.fail(...)，由界面自动退回离线参谋，
 *    绝不让异常冒泡到 EDT。
 *  - 不引入第三方 JSON 库：请求体用 jsonQuote 手工转义，响应只提取 choices[0].message.content 字符串。
 */
public final class AiClient {

    /** 只填 Key 不填端点时使用的默认服务（DeepSeek，OpenAI 兼容）；可用环境变量 FACTORY_AI_ENDPOINT 覆盖。 */
    public static final String DEFAULT_ENDPOINT = "https://api.deepseek.com/v1/chat/completions";
    /** 默认端点对应的默认模型；可用环境变量 FACTORY_AI_MODEL 覆盖。 */
    public static final String DEFAULT_MODEL = "deepseek-chat";

    /**
     * 共享的 HTTP 客户端：HttpClient 线程安全、创建成本高，且每个实例都会带一个常驻 SelectorManager 线程；
     * 复用单例可避免每次提问都新增后台线程。连接超时 8 秒，单次请求超时在请求上设为 20 秒。
     */
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(8))
            .build();

    private AiClient() {
    }

    /** 运行配置：endpoint / apiKey / model。 */
    public static final class Config {
        public final String endpoint;
        public final String apiKey;
        public final String model;

        public Config(String endpoint, String apiKey, String model) {
            this.endpoint = normalizeEndpoint(endpoint);
            this.apiKey = trimToNull(apiKey);
            String m = trimToNull(model);
            this.model = (m == null) ? "gpt-4o-mini" : m;
        }

        public boolean isConfigured() {
            return endpoint != null && apiKey != null;
        }

        /** 从环境变量读取：FACTORY_AI_ENDPOINT / FACTORY_AI_KEY / FACTORY_AI_MODEL（只设了 Key 时端点/模型用默认 DeepSeek）。 */
        public static Config fromEnvironment() {
            String envEndpoint = firstNonBlank(System.getenv("FACTORY_AI_ENDPOINT"), System.getProperty("factory.ai.endpoint"));
            String key = firstNonBlank(System.getenv("FACTORY_AI_KEY"), System.getProperty("factory.ai.key"));
            String envModel = firstNonBlank(System.getenv("FACTORY_AI_MODEL"), System.getProperty("factory.ai.model"));
            boolean defaultEndpoint = envEndpoint == null && key != null;
            String endpoint = envEndpoint != null ? envEndpoint : (defaultEndpoint ? DEFAULT_ENDPOINT : null);
            String model = envModel != null ? envModel : (defaultEndpoint ? DEFAULT_MODEL : null);
            return new Config(endpoint, key, model);
        }

        /**
         * 由界面 Key 输入框生成配置：Key 为空白返回 null（表示只能用离线参谋）；
         * 端点/模型仍优先沿用环境变量，都没设置时用默认的 DeepSeek 兼容接口。
         */
        public static Config fromUiKey(String rawKey) {
            String key = trimToNull(rawKey);
            if (key == null) {
                return null;
            }
            String envEndpoint = firstNonBlank(System.getenv("FACTORY_AI_ENDPOINT"), System.getProperty("factory.ai.endpoint"));
            String envModel = firstNonBlank(System.getenv("FACTORY_AI_MODEL"), System.getProperty("factory.ai.model"));
            String endpoint = envEndpoint != null ? envEndpoint : DEFAULT_ENDPOINT;
            // 没配端点时模型默认 deepseek-chat；用户自己配了端点但没配模型时保留 Config 构造器的原有默认值
            String model = envModel != null ? envModel : (envEndpoint == null ? DEFAULT_MODEL : null);
            return new Config(endpoint, key, model);
        }
    }

    /** 调用结果：要么有 answer，要么有 error，二者必居其一。 */
    public static final class Result {
        public final boolean ok;
        public final String answer;
        public final String error;
        public final long elapsedMs;
        public final String model;

        private Result(boolean ok, String answer, String error, long elapsedMs, String model) {
            this.ok = ok;
            this.answer = answer;
            this.error = error;
            this.elapsedMs = elapsedMs;
            this.model = model;
        }

        static Result ok(String answer, long elapsedMs, String model) {
            return new Result(true, answer, null, elapsedMs, model);
        }

        public static Result fail(String error, long elapsedMs) {
            return new Result(false, null, error == null ? "未知错误" : error, elapsedMs, null);
        }
    }

    /** 发送一次问答请求；不抛异常，全部以 Result 表示成功或失败。 */
    public static Result ask(Config cfg, String systemPrompt, String userPrompt) {
        long start = System.currentTimeMillis();
        if (cfg == null || !cfg.isConfigured()) {
            return Result.fail("未配置 FACTORY_AI_ENDPOINT / FACTORY_AI_KEY", 0);
        }
        try {
            URI uri = URI.create(cfg.endpoint);
            String body = "{\"model\":" + jsonQuote(cfg.model)
                    + ",\"messages\":["
                    + "{\"role\":\"system\",\"content\":" + jsonQuote(systemPrompt) + "},"
                    + "{\"role\":\"user\",\"content\":" + jsonQuote(userPrompt) + "}"
                    + "],\"temperature\":0.3,\"max_tokens\":320,\"stream\":false}";

            HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(20))
                    .header("Content-Type", "application/json; charset=utf-8")
                    .header("Authorization", "Bearer " + cfg.apiKey)
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> response = HTTP.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            long elapsed = System.currentTimeMillis() - start;
            int status = response.statusCode();
            if (status < 200 || status >= 300) {
                String detail = sanitize(response.body());
                return Result.fail("HTTP " + status + (detail.isEmpty() ? "" : "：" + detail), elapsed);
            }
            String content = extractContent(response.body());
            if (content == null || content.trim().isEmpty()) {
                return Result.fail("响应中没有可用的 content 字段", elapsed);
            }
            return Result.ok(content.trim(), elapsed, cfg.model);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Result.fail("请求被中断", System.currentTimeMillis() - start);
        } catch (Exception e) {
            String msg = e.getMessage();
            String name = e.getClass().getSimpleName();
            return Result.fail(name + (msg == null || msg.isBlank() ? "" : "：" + sanitize(msg)),
                    System.currentTimeMillis() - start);
        }
    }

    private static String sanitize(String text) {
        if (text == null) {
            return "";
        }
        String flat = text.replaceAll("\\s+", " ").trim();
        return flat.length() <= 120 ? flat : flat.substring(0, 120) + "…";
    }

    /** 把常见的 base URL 补全成 /chat/completions；已是完整地址则原样返回。 */
    static String normalizeEndpoint(String raw) {
        String s = trimToNull(raw);
        if (s == null) {
            return null;
        }
        while (s.endsWith("/")) {
            s = s.substring(0, s.length() - 1);
        }
        if (!s.endsWith("/chat/completions") && (s.endsWith("/v1") || s.endsWith("/v1beta"))) {
            s = s + "/chat/completions";
        }
        return s;
    }

    private static String trimToNull(String s) {
        if (s == null) {
            return null;
        }
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }

    private static String firstNonBlank(String a, String b) {
        String x = trimToNull(a);
        return x != null ? x : trimToNull(b);
    }

    /** JSON 字符串字面量转义（含引号、反斜杠、换行、制表符、控制字符）。 */
    static String jsonQuote(String s) {
        if (s == null) {
            return "\"\"";
        }
        StringBuilder sb = new StringBuilder(s.length() + 16);
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"':
                    sb.append("\\\"");
                    break;
                case '\\':
                    sb.append("\\\\");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                case '\b':
                    sb.append("\\b");
                    break;
                case '\f':
                    sb.append("\\f");
                    break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        sb.append('"');
        return sb.toString();
    }

    /**
     * 解析从 json[quoteStart] == '"' 开始的 JSON 字符串字面量，返回解码后的内容。
     * 不完整或格式不对时返回 null。
     */
    static String parseJsonString(String json, int quoteStart) {
        if (json == null || quoteStart < 0 || quoteStart >= json.length() || json.charAt(quoteStart) != '"') {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        int i = quoteStart + 1;
        while (i < json.length()) {
            char c = json.charAt(i);
            if (c == '"') {
                return sb.toString();
            }
            if (c == '\\') {
                if (i + 1 >= json.length()) {
                    return null;
                }
                char e = json.charAt(i + 1);
                switch (e) {
                    case '"':
                        sb.append('"');
                        i += 2;
                        break;
                    case '\\':
                        sb.append('\\');
                        i += 2;
                        break;
                    case '/':
                        sb.append('/');
                        i += 2;
                        break;
                    case 'b':
                        sb.append('\b');
                        i += 2;
                        break;
                    case 'f':
                        sb.append('\f');
                        i += 2;
                        break;
                    case 'n':
                        sb.append('\n');
                        i += 2;
                        break;
                    case 'r':
                        sb.append('\r');
                        i += 2;
                        break;
                    case 't':
                        sb.append('\t');
                        i += 2;
                        break;
                    case 'u':
                        if (i + 5 >= json.length()) {
                            return null;
                        }
                        try {
                            int code = Integer.parseInt(json.substring(i + 2, i + 6), 16);
                            sb.append((char) code);
                        } catch (NumberFormatException ex) {
                            return null;
                        }
                        i += 6;
                        break;
                    default:
                        return null;
                }
            } else {
                sb.append(c);
                i++;
            }
        }
        return null;
    }

    /**
     * 从 chat/completions 响应里提取 choices[0].message.content。
     * 找到第一个值为字符串的 content 键即返回；content 为 null 或缺失时返回 null。
     */
    static String extractContent(String responseBody) {
        if (responseBody == null || responseBody.isEmpty()) {
            return null;
        }
        int from = responseBody.indexOf("\"choices\"");
        int searchFrom = from >= 0 ? from : 0;
        int idx = responseBody.indexOf("\"content\"", searchFrom);
        while (idx >= 0) {
            int colon = responseBody.indexOf(':', idx + 9);
            if (colon < 0) {
                return null;
            }
            int q = colon + 1;
            while (q < responseBody.length() && Character.isWhitespace(responseBody.charAt(q))) {
                q++;
            }
            if (q < responseBody.length() && responseBody.charAt(q) == '"') {
                String parsed = parseJsonString(responseBody, q);
                if (parsed != null) {
                    return parsed;
                }
            }
            idx = responseBody.indexOf("\"content\"", idx + 9);
        }
        return null;
    }
}
