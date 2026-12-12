package com.scada.listeners;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.apache.sling.api.resource.LoginException;
import org.apache.sling.api.resource.Resource;
import org.apache.sling.api.resource.ResourceResolver;
import org.apache.sling.api.resource.ResourceResolverFactory;
import org.apache.sling.api.resource.ValueMap;
import org.apache.sling.api.resource.observation.ResourceChange;
import org.apache.sling.api.wrappers.ValueMapDecorator;
import org.junit.jupiter.api.Test;

class ScadaWorkflowAuditListenerTest {

    private static class InMemoryNode {
        final String name;
        final String path;
        final Map<String, Object> props = new LinkedHashMap<>();
        final Map<String, InMemoryNode> children = new LinkedHashMap<>();

        InMemoryNode(String name, String path, Map<String, Object> initialProps) {
            this.name = name;
            this.path = path;
            if (initialProps != null) {
                this.props.putAll(initialProps);
            }
        }

        Resource asResource(InMemoryRepo repo) {
            return (Resource) Proxy.newProxyInstance(
                Resource.class.getClassLoader(),
                new Class<?>[] {Resource.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getName" -> name;
                    case "getPath" -> path;
                    case "getValueMap" -> new ValueMapDecorator(props);
                    case "getChild" -> {
                        InMemoryNode child = children.get(args[0]);
                        yield child == null ? null : child.asResource(repo);
                    }
                    case "getChildren" -> {
                        List<Resource> list = new ArrayList<>();
                        for (InMemoryNode child : children.values()) {
                            list.add(child.asResource(repo));
                        }
                        yield list;
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                }
            );
        }
    }

    private static class InMemoryRepo {
        final Map<String, InMemoryNode> nodes = new LinkedHashMap<>();
        int commitCount = 0;

        InMemoryNode putNode(String path, Map<String, Object> props) {
            String name = path.substring(path.lastIndexOf('/') + 1);
            InMemoryNode node = new InMemoryNode(name, path, props);
            nodes.put(path, node);
            return node;
        }

        ResourceResolverFactory asFactory() {
            ResourceResolver resolver = (ResourceResolver) Proxy.newProxyInstance(
                ResourceResolver.class.getClassLoader(),
                new Class<?>[] {ResourceResolver.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getResource" -> {
                        InMemoryNode n = nodes.get(args[0]);
                        yield n == null ? null : n.asResource(this);
                    }
                    case "create" -> {
                        Resource parentRes = (Resource) args[0];
                        String childName = (String) args[1];
                        @SuppressWarnings("unchecked")
                        Map<String, Object> childProps = (Map<String, Object>) args[2];
                        InMemoryNode parent = nodes.get(parentRes.getPath());
                        String childPath = parent.path + "/" + childName;
                        InMemoryNode child = new InMemoryNode(childName, childPath, childProps);
                        parent.children.put(childName, child);
                        nodes.put(childPath, child);
                        yield child.asResource(this);
                    }
                    case "commit" -> {
                        commitCount++;
                        yield null;
                    }
                    case "close" -> null;
                    default -> throw new UnsupportedOperationException(method.getName());
                }
            );

            return (ResourceResolverFactory) Proxy.newProxyInstance(
                ResourceResolverFactory.class.getClassLoader(),
                new Class<?>[] {ResourceResolverFactory.class},
                (proxy, method, args) -> {
                    if ("getServiceResourceResolver".equals(method.getName())) {
                        @SuppressWarnings("unchecked")
                        Map<String, Object> authInfo = (Map<String, Object>) args[0];
                        assertEquals(
                            ScadaWorkflowAuditListener.SUBSERVICE_NAME,
                            authInfo.get(ResourceResolverFactory.SUBSERVICE)
                        );
                        return resolver;
                    }
                    throw new UnsupportedOperationException(method.getName());
                }
            );
        }
    }

    @Test
    void tracksOnlyDirectIncidentNodesAndIgnoresWorkflowHistory() {
        assertTrue(ScadaWorkflowAuditListener.isTrackedIncidentPath("/content/scada/incidents/inc-001"));
        assertTrue(ScadaWorkflowAuditListener.isTrackedIncidentPath("/content/scada/incidents/inc_wf_1"));
        assertFalse(ScadaWorkflowAuditListener.isTrackedIncidentPath("/content/scada/incidents"));
        assertFalse(ScadaWorkflowAuditListener.isTrackedIncidentPath("/content/scada/incidents/inc-001/workflowHistory"));
        assertFalse(ScadaWorkflowAuditListener.isTrackedIncidentPath("/content/scada/incidents/inc-001/workflowHistory/entry-1"));
        assertFalse(ScadaWorkflowAuditListener.isTrackedIncidentPath("/content/dam/scada/COMP-04"));
        assertFalse(ScadaWorkflowAuditListener.isTrackedIncidentPath(null));
    }

    @Test
    void recordsFullLifecycleOpenDispatchedResolvedAndDeduplicates() {
        InMemoryRepo repo = new InMemoryRepo();
        String path = "/content/scada/incidents/inc-wf-01";
        InMemoryNode incident = repo.putNode(path, Map.of(
            "assetId", "COMP-04",
            "severity", "CRITICAL",
            "status", "OPEN"
        ));

        Clock fixedClock = Clock.fixed(Instant.parse("2026-12-12T06:00:00Z"), ZoneOffset.UTC);
        ScadaWorkflowAuditListener listener = new ScadaWorkflowAuditListener(
            repo.asFactory(),
            Map.of(ScadaWorkflowAuditListener.ENV_RUN_MODE, "author")::get,
            fixedClock
        );

        // 1. OPEN (ADDED)
        listener.onChange(List.of(new ResourceChange(ResourceChange.ChangeType.ADDED, path, false)));
        // Duplicate CHANGED immediately with same status=OPEN should be ignored
        listener.onChange(List.of(new ResourceChange(ResourceChange.ChangeType.CHANGED, path, false)));

        InMemoryNode history = incident.children.get("workflowHistory");
        assertEquals(1, history.children.size());
        assertEquals(1, repo.commitCount);

        // 2. DISPATCHED
        incident.props.put("status", "DISPATCHED");
        incident.props.put("dispatchedTo", "Ops Team Alpha");
        listener.onChange(List.of(new ResourceChange(ResourceChange.ChangeType.CHANGED, path, false)));
        assertEquals(2, history.children.size());
        assertEquals(2, repo.commitCount);

        // 3. RESOLVED
        incident.props.put("status", "RESOLVED");
        incident.props.put("resolvedBy", "Jane Doe");
        listener.onChange(List.of(new ResourceChange(ResourceChange.ChangeType.CHANGED, path, false)));
        assertEquals(3, history.children.size());
        assertEquals(3, repo.commitCount);

        List<InMemoryNode> entries = new ArrayList<>(history.children.values());
        assertEquals("OPEN", entries.get(0).props.get("status"));
        assertEquals("INCIDENT_OPENED", entries.get(0).props.get("action"));
        assertEquals("system", entries.get(0).props.get("actor"));
        assertEquals("2026-12-12T06:00:00Z", entries.get(0).props.get("timestamp"));

        assertEquals("DISPATCHED", entries.get(1).props.get("status"));
        assertEquals("CREW_DISPATCHED", entries.get(1).props.get("action"));
        assertEquals("Ops Team Alpha", entries.get(1).props.get("actor"));

        assertEquals("RESOLVED", entries.get(2).props.get("status"));
        assertEquals("INCIDENT_RESOLVED", entries.get(2).props.get("action"));
        assertEquals("Jane Doe", entries.get(2).props.get("actor"));
        assertTrue(((String) entries.get(2).props.get("summary")).contains("Jane Doe"));
    }

    @Test
    void skipsAuditLoggingOnPublishRunMode() {
        InMemoryRepo repo = new InMemoryRepo();
        String path = "/content/scada/incidents/inc-pub-01";
        InMemoryNode incident = repo.putNode(path, Map.of("assetId", "PUMP-02", "status", "OPEN"));

        ScadaWorkflowAuditListener listener = new ScadaWorkflowAuditListener(
            repo.asFactory(),
            Map.of(ScadaWorkflowAuditListener.ENV_RUN_MODE, "publish")::get,
            Clock.systemUTC()
        );

        listener.onChange(List.of(new ResourceChange(ResourceChange.ChangeType.ADDED, path, false)));

        assertEquals(0, repo.commitCount);
        assertFalse(incident.children.containsKey("workflowHistory"));
    }

    @Test
    void handlesLoginExceptionGracefully() {
        ResourceResolverFactory failingFactory = (ResourceResolverFactory) Proxy.newProxyInstance(
            ResourceResolverFactory.class.getClassLoader(),
            new Class<?>[] {ResourceResolverFactory.class},
            (proxy, method, args) -> {
                if ("getServiceResourceResolver".equals(method.getName())) {
                    throw new LoginException("Service user mapping missing");
                }
                throw new UnsupportedOperationException(method.getName());
            }
        );

        ScadaWorkflowAuditListener listener = new ScadaWorkflowAuditListener(
            failingFactory,
            key -> null,
            Clock.systemUTC()
        );

        // Must not throw
        listener.onChange(List.of(
            new ResourceChange(ResourceChange.ChangeType.ADDED, "/content/scada/incidents/inc-err", false)
        ));
    }
}
