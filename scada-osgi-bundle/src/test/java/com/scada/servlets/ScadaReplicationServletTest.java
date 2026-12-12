package com.scada.servlets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.apache.sling.api.SlingHttpServletRequest;
import org.apache.sling.api.SlingHttpServletResponse;
import org.apache.sling.api.resource.Resource;
import org.apache.sling.api.resource.ResourceResolver;
import org.apache.sling.api.resource.ValueMap;
import org.apache.sling.api.wrappers.ValueMapDecorator;
import org.junit.jupiter.api.Test;

class ScadaReplicationServletTest {

    private record RecordedCall(
        String url,
        Map<String, String> headers,
        String body,
        String username,
        String password
    ) {}

    private static class ResponseCapture {
        int status = 200;
        String contentType;
        final StringWriter writer = new StringWriter();
        final PrintWriter printWriter = new PrintWriter(writer);

        SlingHttpServletResponse asProxy() {
            return (SlingHttpServletResponse) Proxy.newProxyInstance(
                SlingHttpServletResponse.class.getClassLoader(),
                new Class<?>[] {SlingHttpServletResponse.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "setStatus" -> {
                        status = (Integer) args[0];
                        yield null;
                    }
                    case "setContentType" -> {
                        contentType = (String) args[0];
                        yield null;
                    }
                    case "setCharacterEncoding" -> null;
                    case "getWriter" -> printWriter;
                    default -> throw new UnsupportedOperationException(method.getName());
                }
            );
        }

        String body() {
            printWriter.flush();
            return writer.toString();
        }
    }

    private static Resource mockResource(Map<String, Object> props) {
        return mockResource(props, Map.of());
    }

    private static Resource mockResource(Map<String, Object> props, Map<String, Resource> children) {
        ValueMap valueMap = new ValueMapDecorator(props);
        return (Resource) Proxy.newProxyInstance(
            Resource.class.getClassLoader(),
            new Class<?>[] {Resource.class},
            (proxy, method, args) -> switch (method.getName()) {
                case "getValueMap" -> valueMap;
                case "getChild" -> children.get(args[0]);
                case "getChildren" -> List.copyOf(children.values());
                case "getName" -> props.getOrDefault("_name", "");
                default -> throw new UnsupportedOperationException(method.getName());
            }
        );
    }

    private static SlingHttpServletRequest mockRequest(
        String userId,
        String pathParam,
        Map<String, Resource> resources
    ) {
        ResourceResolver resolver = (ResourceResolver) Proxy.newProxyInstance(
            ResourceResolver.class.getClassLoader(),
            new Class<?>[] {ResourceResolver.class},
            (proxy, method, args) -> switch (method.getName()) {
                case "getUserID" -> userId;
                case "getResource" -> resources.get(args[0]);
                default -> throw new UnsupportedOperationException(method.getName());
            }
        );

        return (SlingHttpServletRequest) Proxy.newProxyInstance(
            SlingHttpServletRequest.class.getClassLoader(),
            new Class<?>[] {SlingHttpServletRequest.class},
            (proxy, method, args) -> switch (method.getName()) {
                case "getResourceResolver" -> resolver;
                case "getRemoteUser" -> userId;
                case "getParameter" -> "path".equals(args[0]) ? pathParam : null;
                default -> throw new UnsupportedOperationException(method.getName());
            }
        );
    }

    @Test
    void validatesIncidentPathsStrictly() {
        assertTrue(ScadaReplicationServlet.isValidIncidentPath("/content/scada/incidents/inc-001"));
        assertTrue(ScadaReplicationServlet.isValidIncidentPath("/content/scada/incidents/inc_e2e-2026"));
        assertFalse(ScadaReplicationServlet.isValidIncidentPath(null));
        assertFalse(ScadaReplicationServlet.isValidIncidentPath(""));
        assertFalse(ScadaReplicationServlet.isValidIncidentPath("/content/scada/incidents/"));
        assertFalse(ScadaReplicationServlet.isValidIncidentPath("/content/scada/incidents/../secret"));
        assertFalse(ScadaReplicationServlet.isValidIncidentPath("/system/console"));
        assertFalse(ScadaReplicationServlet.isValidIncidentPath("/content/scada/incidents/inc-001.infinity.json"));
    }

    @Test
    void replicatesIncidentToPublishAndInvalidatesDispatcherCache() throws Exception {
        List<RecordedCall> calls = new ArrayList<>();
        Map<String, String> env = Map.of(
            ScadaReplicationServlet.ENV_RUN_MODE, "author",
            ScadaReplicationServlet.ENV_PUBLISH_URL, "http://sling-publish:8080",
            ScadaReplicationServlet.ENV_PUBLISH_USER, "admin",
            ScadaReplicationServlet.ENV_PUBLISH_PASSWORD, "admin",
            ScadaReplicationServlet.ENV_DISPATCHER_INVALIDATE_URL, "http://dispatcher:80/dispatcher/invalidate.cache"
        );

        ScadaReplicationServlet servlet = new ScadaReplicationServlet(
            env::get,
            (url, headers, body, user, pass) -> {
                calls.add(new RecordedCall(url, headers, body, user, pass));
                return new ScadaReplicationServlet.HttpResult(200, "{\"ok\":true}");
            }
        );

        Map<String, Object> props = new LinkedHashMap<>();
        props.put("jcr:primaryType", "nt:unstructured");
        props.put("sling:resourceType", "scada/components/incident");
        props.put("assetId", "COMP-04");
        props.put("severity", "CRITICAL");
        props.put("alertMessage", "High Discharge Pressure (145 PSI)");
        props.put("aiSop", "1. Verify suction valve.");
        props.put("status", "DISPATCHED");
        props.put("dispatchedTo", "Ops Team Alpha");

        String path = "/content/scada/incidents/inc-001";
        SlingHttpServletRequest req = mockRequest("admin", path, Map.of(path, mockResource(props)));
        ResponseCapture resp = new ResponseCapture();

        servlet.doPost(req, resp.asProxy());

        assertEquals(200, resp.status);
        assertEquals("application/json", resp.contentType);
        assertTrue(resp.body().contains("\"replicated\":true"));
        assertTrue(resp.body().contains("\"cacheInvalidated\":true"));
        assertTrue(resp.body().contains("\"status\":\"DISPATCHED\""));
        assertTrue(resp.body().contains("\"dispatchedTo\":\"Ops Team Alpha\""));

        assertEquals(2, calls.size());
        RecordedCall publishCall = calls.get(0);
        assertEquals("http://sling-publish:8080/content/scada/incidents/inc-001", publishCall.url());
        assertEquals("admin", publishCall.username());
        assertTrue(publishCall.body().contains("assetId=COMP-04"));
        assertTrue(publishCall.body().contains("status=DISPATCHED"));
        assertTrue(publishCall.body().contains("dispatchedTo=Ops+Team+Alpha"));

        RecordedCall flushCall = calls.get(1);
        assertEquals("http://dispatcher:80/dispatcher/invalidate.cache", flushCall.url());
        assertEquals("Activate", flushCall.headers().get("CQ-Action"));
        assertEquals(path, flushCall.headers().get("CQ-Handle"));
    }

    @Test
    void rejectsReplicationOnPublishRunMode() throws Exception {
        ScadaReplicationServlet servlet = new ScadaReplicationServlet(
            Map.of(ScadaReplicationServlet.ENV_RUN_MODE, "publish")::get,
            (url, headers, body, user, pass) -> new ScadaReplicationServlet.HttpResult(200, "")
        );

        ResponseCapture resp = new ResponseCapture();
        servlet.doPost(mockRequest("admin", "/content/scada/incidents/inc-001", Map.of()), resp.asProxy());

        assertEquals(403, resp.status);
        assertTrue(resp.body().contains("\"replicated\":false"));
    }

    @Test
    void rejectsAnonymousRequests() throws Exception {
        ScadaReplicationServlet servlet = new ScadaReplicationServlet(
            key -> null,
            (url, headers, body, user, pass) -> new ScadaReplicationServlet.HttpResult(200, "")
        );

        ResponseCapture resp = new ResponseCapture();
        servlet.doPost(mockRequest("anonymous", "/content/scada/incidents/inc-001", Map.of()), resp.asProxy());

        assertEquals(401, resp.status);
        assertTrue(resp.body().contains("Authentication required"));
    }

    @Test
    void returns400ForInvalidPathAnd404ForMissingResource() throws Exception {
        ScadaReplicationServlet servlet = new ScadaReplicationServlet(
            key -> null,
            (url, headers, body, user, pass) -> new ScadaReplicationServlet.HttpResult(200, "")
        );

        ResponseCapture badReq = new ResponseCapture();
        servlet.doPost(mockRequest("admin", "/system/console", Map.of()), badReq.asProxy());
        assertEquals(400, badReq.status);

        ResponseCapture notFound = new ResponseCapture();
        servlet.doPost(mockRequest("admin", "/content/scada/incidents/inc-missing", Map.of()), notFound.asProxy());
        assertEquals(404, notFound.status);
    }

    @Test
    void returns502WhenPublishPushFails() throws Exception {
        ScadaReplicationServlet servlet = new ScadaReplicationServlet(
            key -> null,
            (url, headers, body, user, pass) -> {
                throw new IOException("Connection refused");
            }
        );

        String path = "/content/scada/incidents/inc-001";
        SlingHttpServletRequest req = mockRequest("admin", path, Map.of(path, mockResource(Map.of("assetId", "PUMP-02"))));
        ResponseCapture resp = new ResponseCapture();

        servlet.doPost(req, resp.asProxy());

        assertEquals(502, resp.status);
        assertTrue(resp.body().contains("Failed to push incident to publish"));
    }

    @Test
    void replicatesResolvedIncidentAndWorkflowHistoryToPublish() throws Exception {
        List<RecordedCall> calls = new ArrayList<>();
        Map<String, String> env = Map.of(
            ScadaReplicationServlet.ENV_RUN_MODE, "author",
            ScadaReplicationServlet.ENV_PUBLISH_URL, "http://sling-publish:8080",
            ScadaReplicationServlet.ENV_PUBLISH_USER, "admin",
            ScadaReplicationServlet.ENV_PUBLISH_PASSWORD, "admin",
            ScadaReplicationServlet.ENV_DISPATCHER_INVALIDATE_URL, "http://dispatcher:80/dispatcher/invalidate.cache"
        );

        ScadaReplicationServlet servlet = new ScadaReplicationServlet(
            env::get,
            (url, headers, body, user, pass) -> {
                calls.add(new RecordedCall(url, headers, body, user, pass));
                return new ScadaReplicationServlet.HttpResult(200, "{\"ok\":true}");
            }
        );

        Resource auditEntry = mockResource(Map.of(
            "_name", "entry-1",
            "status", "RESOLVED",
            "action", "INCIDENT_RESOLVED",
            "eventType", "CHANGED",
            "actor", "Shift Lead Maria",
            "timestamp", "2026-12-12T06:05:00Z",
            "summary", "Incident resolved by Shift Lead Maria"
        ));
        Resource historyFolder = mockResource(Map.of("_name", "workflowHistory"), Map.of("entry-1", auditEntry));

        Map<String, Object> props = new LinkedHashMap<>();
        props.put("jcr:primaryType", "nt:unstructured");
        props.put("sling:resourceType", "scada/components/incident");
        props.put("assetId", "COMP-04");
        props.put("severity", "CRITICAL");
        props.put("status", "RESOLVED");
        props.put("dispatchedTo", "Ops Team Alpha");
        props.put("resolvedBy", "Shift Lead Maria");

        String path = "/content/scada/incidents/inc-wf-01";
        Resource incident = mockResource(props, Map.of("workflowHistory", historyFolder));
        ResponseCapture resp = new ResponseCapture();

        servlet.doPost(mockRequest("admin", path, Map.of(path, incident)), resp.asProxy());

        assertEquals(200, resp.status);
        assertTrue(resp.body().contains("\"status\":\"RESOLVED\""));
        assertTrue(resp.body().contains("\"resolvedBy\":\"Shift Lead Maria\""));
        assertTrue(resp.body().contains("\"workflowHistorySynced\":1"));

        // Calls: 1) incident node, 2) workflowHistory folder, 3) entry-1, 4) dispatcher flush
        assertEquals(4, calls.size());
        assertTrue(calls.get(0).body().contains("resolvedBy=Shift+Lead+Maria"));
        assertEquals("http://sling-publish:8080/content/scada/incidents/inc-wf-01/workflowHistory", calls.get(1).url());
        assertEquals("http://sling-publish:8080/content/scada/incidents/inc-wf-01/workflowHistory/entry-1", calls.get(2).url());
        assertEquals("http://dispatcher:80/dispatcher/invalidate.cache", calls.get(3).url());
    }
}
