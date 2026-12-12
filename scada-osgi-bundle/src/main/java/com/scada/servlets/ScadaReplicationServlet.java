package com.scada.servlets;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;
import javax.servlet.Servlet;
import javax.servlet.ServletException;
import javax.servlet.http.HttpServletResponse;
import org.apache.sling.api.SlingHttpServletRequest;
import org.apache.sling.api.SlingHttpServletResponse;
import org.apache.sling.api.resource.Resource;
import org.apache.sling.api.resource.ResourceResolver;
import org.apache.sling.api.resource.ValueMap;
import org.apache.sling.api.servlets.SlingAllMethodsServlet;
import org.osgi.service.component.annotations.Component;

/**
 * Lightweight AEM-style Author-to-Publish replication endpoint registered at
 * {@code POST /bin/scada/replicate}.
 *
 * <p>Reads the target incident node from the Author JCR repository, pushes its properties to the
 * Publish instance via Sling POST Servlet, and triggers the Apache Dispatcher cache-invalidation
 * hook ({@code /dispatcher/invalidate.cache}) using AEM-style {@code CQ-Action} and
 * {@code CQ-Handle} headers.
 */
@Component(
    service = Servlet.class,
    property = {
        "sling.servlet.paths=/bin/scada/replicate",
        "sling.servlet.methods=POST",
        "service.description=SCADA Author-to-Publish Incident Replication Servlet"
    }
)
public class ScadaReplicationServlet extends SlingAllMethodsServlet {

    private static final long serialVersionUID = 1L;

    static final String ENV_RUN_MODE = "SCADA_RUN_MODE";
    static final String ENV_PUBLISH_URL = "SCADA_PUBLISH_URL";
    static final String ENV_PUBLISH_USER = "SCADA_PUBLISH_USER";
    static final String ENV_PUBLISH_PASSWORD = "SCADA_PUBLISH_PASSWORD";
    static final String ENV_DISPATCHER_INVALIDATE_URL = "SCADA_DISPATCHER_INVALIDATE_URL";

    static final String DEFAULT_PUBLISH_URL = "http://sling-publish:8080";
    static final String DEFAULT_PUBLISH_USER = "admin";
    static final String DEFAULT_PUBLISH_PASSWORD = "admin";
    static final String DEFAULT_DISPATCHER_INVALIDATE_URL = "http://dispatcher:80/dispatcher/invalidate.cache";

    private static final Pattern INCIDENT_PATH_PATTERN =
        Pattern.compile("^/content/scada/incidents/[A-Za-z0-9_-]+$");

    private static final int HTTP_TIMEOUT_MS = 10_000;

    private final transient Function<String, String> envProvider;
    private final transient HttpTransport httpTransport;

    @FunctionalInterface
    interface HttpTransport {
        HttpResult post(
            String url,
            Map<String, String> headers,
            String body,
            String username,
            String password
        ) throws IOException;
    }

    record HttpResult(int statusCode, String body) {}

    public ScadaReplicationServlet() {
        this(System::getenv, ScadaReplicationServlet::defaultHttpPost);
    }

    ScadaReplicationServlet(Function<String, String> envProvider, HttpTransport httpTransport) {
        this.envProvider = envProvider;
        this.httpTransport = httpTransport;
    }

    @Override
    protected void doPost(SlingHttpServletRequest request, SlingHttpServletResponse response)
        throws ServletException, IOException {

        response.setContentType("application/json");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());

        String runMode = getEnvOrDefault(ENV_RUN_MODE, "author");
        if ("publish".equalsIgnoreCase(runMode)) {
            writeJsonError(
                response,
                HttpServletResponse.SC_FORBIDDEN,
                "Replication is disabled on publish instances"
            );
            return;
        }

        ResourceResolver resolver = request.getResourceResolver();
        String userId = resolver != null ? resolver.getUserID() : request.getRemoteUser();
        if (userId == null || userId.isBlank() || "anonymous".equalsIgnoreCase(userId)) {
            writeJsonError(
                response,
                HttpServletResponse.SC_UNAUTHORIZED,
                "Authentication required for replication"
            );
            return;
        }

        String path = request.getParameter("path");
        if (!isValidIncidentPath(path)) {
            writeJsonError(
                response,
                HttpServletResponse.SC_BAD_REQUEST,
                "Invalid incident path. Expected /content/scada/incidents/<id>"
            );
            return;
        }

        Resource incidentResource = resolver.getResource(path);
        if (incidentResource == null) {
            writeJsonError(
                response,
                HttpServletResponse.SC_NOT_FOUND,
                "Incident resource not found on author: " + path
            );
            return;
        }

        Map<String, String> payload = extractIncidentPayload(incidentResource.getValueMap());
        String encodedForm = encodeForm(payload);

        String publishBaseUrl = stripTrailingSlash(getEnvOrDefault(ENV_PUBLISH_URL, DEFAULT_PUBLISH_URL));
        String publishTargetUrl = publishBaseUrl + path;
        String publishUser = getEnvOrDefault(ENV_PUBLISH_USER, DEFAULT_PUBLISH_USER);
        String publishPassword = getEnvOrDefault(ENV_PUBLISH_PASSWORD, DEFAULT_PUBLISH_PASSWORD);

        Map<String, String> publishHeaders = new LinkedHashMap<>();
        publishHeaders.put("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
        publishHeaders.put("Accept", "application/json");

        HttpResult publishResult;
        try {
            publishResult = httpTransport.post(
                publishTargetUrl,
                publishHeaders,
                encodedForm,
                publishUser,
                publishPassword
            );
        } catch (IOException e) {
            writeJsonError(
                response,
                HttpServletResponse.SC_BAD_GATEWAY,
                "Failed to push incident to publish: " + e.getMessage()
            );
            return;
        }

        if (publishResult.statusCode() < 200 || publishResult.statusCode() >= 300) {
            response.setStatus(HttpServletResponse.SC_BAD_GATEWAY);
            response.getWriter().write(
                "{\"replicated\":false,\"path\":" + jsonString(path)
                    + ",\"publishUrl\":" + jsonString(publishTargetUrl)
                    + ",\"publishStatus\":" + publishResult.statusCode()
                    + ",\"error\":\"Publish instance rejected replication\"}"
            );
            return;
        }

        int workflowHistorySynced = replicateWorkflowHistory(
            incidentResource,
            publishTargetUrl,
            publishHeaders,
            publishUser,
            publishPassword
        );

        String dispatcherUrl = getEnvRaw(ENV_DISPATCHER_INVALIDATE_URL, DEFAULT_DISPATCHER_INVALIDATE_URL);
        boolean cacheInvalidated = false;
        int dispatcherStatus = 0;
        String dispatcherError = null;

        if (!dispatcherUrl.isBlank()) {
            Map<String, String> flushHeaders = new LinkedHashMap<>();
            flushHeaders.put("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
            flushHeaders.put("CQ-Action", "Activate");
            flushHeaders.put("CQ-Handle", path);

            Map<String, String> flushForm = new LinkedHashMap<>();
            flushForm.put("path", path);
            flushForm.put("action", "Activate");

            try {
                HttpResult flushResult = httpTransport.post(
                    dispatcherUrl,
                    flushHeaders,
                    encodeForm(flushForm),
                    null,
                    null
                );
                dispatcherStatus = flushResult.statusCode();
                cacheInvalidated = dispatcherStatus >= 200 && dispatcherStatus < 300;
            } catch (IOException e) {
                dispatcherError = e.getMessage();
            }
        }

        response.setStatus(HttpServletResponse.SC_OK);
        StringBuilder json = new StringBuilder();
        json.append('{');
        json.append("\"replicated\":true");
        json.append(",\"path\":").append(jsonString(path));
        json.append(",\"publishUrl\":").append(jsonString(publishTargetUrl));
        json.append(",\"publishStatus\":").append(publishResult.statusCode());
        json.append(",\"status\":").append(jsonString(payload.get("status")));
        json.append(",\"dispatchedTo\":").append(jsonString(payload.get("dispatchedTo")));
        json.append(",\"resolvedBy\":").append(jsonString(payload.get("resolvedBy")));
        json.append(",\"workflowHistorySynced\":").append(workflowHistorySynced);
        json.append(",\"cacheInvalidated\":").append(cacheInvalidated);
        json.append(",\"dispatcherStatus\":").append(dispatcherStatus);
        if (dispatcherError != null) {
            json.append(",\"dispatcherError\":").append(jsonString(dispatcherError));
        }
        json.append('}');
        response.getWriter().write(json.toString());
    }

    static boolean isValidIncidentPath(String path) {
        return path != null && INCIDENT_PATH_PATTERN.matcher(path).matches();
    }

    static Map<String, String> extractIncidentPayload(ValueMap props) {
        Map<String, String> payload = new LinkedHashMap<>();
        payload.put("jcr:primaryType", props.get("jcr:primaryType", "nt:unstructured"));
        payload.put("sling:resourceType", props.get("sling:resourceType", "scada/components/incident"));
        payload.put("assetId", props.get("assetId", ""));
        payload.put("severity", props.get("severity", ""));
        payload.put("alertMessage", props.get("alertMessage", ""));
        payload.put("aiSop", props.get("aiSop", ""));
        String status = props.get("status", "OPEN");
        payload.put("status", (status == null || status.isBlank()) ? "OPEN" : status);
        payload.put("dispatchedTo", props.get("dispatchedTo", ""));
        payload.put("resolvedBy", props.get("resolvedBy", ""));
        return payload;
    }

    private int replicateWorkflowHistory(
        Resource incidentResource,
        String publishIncidentUrl,
        Map<String, String> publishHeaders,
        String publishUser,
        String publishPassword
    ) {
        Resource historyFolder = incidentResource.getChild("workflowHistory");
        if (historyFolder == null) {
            return 0;
        }
        int synced = 0;
        boolean folderCreated = false;
        String historyFolderUrl = publishIncidentUrl + "/workflowHistory";
        for (Resource entry : historyFolder.getChildren()) {
            String name = entry.getName();
            if (name == null || name.startsWith("jcr:") || name.startsWith("rep:")) {
                continue;
            }
            try {
                if (!folderCreated) {
                    Map<String, String> folderPayload = new LinkedHashMap<>();
                    folderPayload.put("jcr:primaryType", "nt:unstructured");
                    httpTransport.post(
                        historyFolderUrl,
                        publishHeaders,
                        encodeForm(folderPayload),
                        publishUser,
                        publishPassword
                    );
                    folderCreated = true;
                }
                ValueMap vm = entry.getValueMap();
                Map<String, String> entryPayload = new LinkedHashMap<>();
                entryPayload.put("jcr:primaryType", "nt:unstructured");
                entryPayload.put("status", vm.get("status", ""));
                entryPayload.put("action", vm.get("action", ""));
                entryPayload.put("eventType", vm.get("eventType", ""));
                entryPayload.put("actor", vm.get("actor", ""));
                entryPayload.put("timestamp", vm.get("timestamp", ""));
                entryPayload.put("summary", vm.get("summary", ""));
                HttpResult entryRes = httpTransport.post(
                    historyFolderUrl + "/" + name,
                    publishHeaders,
                    encodeForm(entryPayload),
                    publishUser,
                    publishPassword
                );
                if (entryRes.statusCode() >= 200 && entryRes.statusCode() < 300) {
                    synced++;
                }
            } catch (IOException ignored) {
                // Non-fatal: incident node is already replicated on Publish
            }
        }
        return synced;
    }

    static String encodeForm(Map<String, String> fields) {
        StringBuilder sb = new StringBuilder();
        boolean first = true;
        for (Map.Entry<String, String> entry : fields.entrySet()) {
            if (!first) {
                sb.append('&');
            }
            first = false;
            sb.append(URLEncoder.encode(entry.getKey(), StandardCharsets.UTF_8));
            sb.append('=');
            sb.append(URLEncoder.encode(entry.getValue() == null ? "" : entry.getValue(), StandardCharsets.UTF_8));
        }
        return sb.toString();
    }

    private static HttpResult defaultHttpPost(
        String targetUrl,
        Map<String, String> headers,
        String body,
        String username,
        String password
    ) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(targetUrl).openConnection();
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(HTTP_TIMEOUT_MS);
        conn.setReadTimeout(HTTP_TIMEOUT_MS);
        conn.setDoOutput(true);

        if (headers != null) {
            for (Map.Entry<String, String> header : headers.entrySet()) {
                conn.setRequestProperty(header.getKey(), header.getValue());
            }
        }
        if (username != null && !username.isBlank()) {
            String rawCreds = username + ":" + (password == null ? "" : password);
            String encoded = Base64.getEncoder().encodeToString(rawCreds.getBytes(StandardCharsets.UTF_8));
            conn.setRequestProperty("Authorization", "Basic " + encoded);
        }

        byte[] payloadBytes = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
        conn.setFixedLengthStreamingMode(payloadBytes.length);
        try (OutputStream os = conn.getOutputStream()) {
            os.write(payloadBytes);
        }

        int statusCode = conn.getResponseCode();
        InputStream responseStream = statusCode >= 400 ? conn.getErrorStream() : conn.getInputStream();
        String responseBody = "";
        if (responseStream != null) {
            try (InputStream is = responseStream) {
                responseBody = new String(is.readAllBytes(), StandardCharsets.UTF_8);
            }
        }
        conn.disconnect();
        return new HttpResult(statusCode, responseBody);
    }

    private String getEnvOrDefault(String key, String defaultValue) {
        String val = envProvider.apply(key);
        return (val == null || val.isBlank()) ? defaultValue : val.trim();
    }

    private String getEnvRaw(String key, String defaultValue) {
        String val = envProvider.apply(key);
        return val == null ? defaultValue : val.trim();
    }

    private static String stripTrailingSlash(String url) {
        String result = url;
        while (result.endsWith("/")) {
            result = result.substring(0, result.length() - 1);
        }
        return result;
    }

    private static void writeJsonError(SlingHttpServletResponse response, int status, String message)
        throws IOException {
        response.setStatus(status);
        response.getWriter().write(
            "{\"replicated\":false,\"error\":" + jsonString(message) + "}"
        );
    }

    static String jsonString(String value) {
        if (value == null) {
            return "null";
        }
        StringBuilder sb = new StringBuilder(value.length() + 2);
        sb.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"':
                    sb.append("\\\"");
                    break;
                case '\\':
                    sb.append("\\\\");
                    break;
                case '\b':
                    sb.append("\\b");
                    break;
                case '\f':
                    sb.append("\\f");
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
                default:
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                    break;
            }
        }
        sb.append('"');
        return sb.toString();
    }
}
