package com.scada.models;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import org.apache.sling.api.resource.Resource;
import org.apache.sling.api.resource.ResourceResolver;
import org.apache.sling.api.wrappers.ValueMapDecorator;
import org.junit.jupiter.api.Test;

class ScadaIncidentModelTest {

    private static void setField(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static Resource mockResource(
        String name,
        String path,
        Map<String, Object> props,
        Map<String, Resource> children,
        ResourceResolver resolver
    ) {
        return (Resource) Proxy.newProxyInstance(
            Resource.class.getClassLoader(),
            new Class<?>[] {Resource.class},
            (proxy, method, args) -> switch (method.getName()) {
                case "getName" -> name;
                case "getPath" -> path;
                case "getValueMap" -> new ValueMapDecorator(props);
                case "getChild" -> children.get(args[0]);
                case "getChildren" -> List.copyOf(children.values());
                case "getResourceResolver" -> resolver;
                default -> throw new UnsupportedOperationException(method.getName());
            }
        );
    }

    @Test
    void criticalIncidentReturnsP1AndEscalatedTrue() throws Exception {
        ScadaIncidentModel model = new ScadaIncidentModel();
        setField(model, "assetId", "COMP-04");
        setField(model, "severity", "CRITICAL");
        setField(model, "alertMessage", "High Discharge Pressure (145 PSI)");
        setField(model, "aiSop", "1. Verify suction valve position.");

        assertEquals("COMP-04", model.getAssetId());
        assertEquals("CRITICAL", model.getSeverity());
        assertEquals("High Discharge Pressure (145 PSI)", model.getAlertMessage());
        assertEquals("1. Verify suction valve position.", model.getAiSop());
        assertEquals("P1 - IMMEDIATE DISPATCH", model.getPriorityLevel());
        assertTrue(model.isEscalated());
    }

    @Test
    void warningIncidentReturnsP2AndEscalatedFalse() throws Exception {
        ScadaIncidentModel model = new ScadaIncidentModel();
        setField(model, "assetId", "PUMP-02");
        setField(model, "severity", "WARNING");

        assertEquals("P2 - SCHEDULED CHECK", model.getPriorityLevel());
        assertFalse(model.isEscalated());
    }

    @Test
    void statusAndDispatchedToDefaultToOpenAndEmpty() {
        ScadaIncidentModel model = new ScadaIncidentModel();

        assertEquals("OPEN", model.getStatus());
        assertEquals("", model.getDispatchedTo());
        assertEquals("", model.getResolvedBy());
        assertFalse(model.isDispatched());
        assertFalse(model.isResolved());
        assertTrue(model.getWorkflowHistory().isEmpty());
        assertTrue(model.getDamAssets().isEmpty());
    }

    @Test
    void blankStatusFallsBackToOpen() throws Exception {
        ScadaIncidentModel model = new ScadaIncidentModel();
        setField(model, "status", "   ");

        assertEquals("OPEN", model.getStatus());
        assertFalse(model.isDispatched());
        assertFalse(model.isResolved());
    }

    @Test
    void dispatchedIncidentExposesStatusAndCrew() throws Exception {
        ScadaIncidentModel model = new ScadaIncidentModel();
        setField(model, "assetId", "COMP-04");
        setField(model, "severity", "CRITICAL");
        setField(model, "status", "DISPATCHED");
        setField(model, "dispatchedTo", "Ops Team Alpha");

        assertEquals("DISPATCHED", model.getStatus());
        assertEquals("Ops Team Alpha", model.getDispatchedTo());
        assertTrue(model.isDispatched());
        assertFalse(model.isResolved());
    }

    @Test
    void resolvedIncidentExposesResolvedByAndState() throws Exception {
        ScadaIncidentModel model = new ScadaIncidentModel();
        setField(model, "assetId", "COMP-04");
        setField(model, "severity", "CRITICAL");
        setField(model, "status", "RESOLVED");
        setField(model, "dispatchedTo", "Ops Team Alpha");
        setField(model, "resolvedBy", "Shift Lead Maria");

        assertEquals("RESOLVED", model.getStatus());
        assertEquals("Shift Lead Maria", model.getResolvedBy());
        assertTrue(model.isResolved());
        assertFalse(model.isDispatched());
        assertEquals("/content/dam/scada/COMP-04", model.getDamFolderPath());
    }

    @Test
    void readsSortedWorkflowHistoryAndDamAssetsFromResource() throws Exception {
        Resource entry2 = mockResource(
            "entry-2",
            "/content/scada/incidents/inc-001/workflowHistory/entry-2",
            Map.of(
                "status", "RESOLVED",
                "action", "INCIDENT_RESOLVED",
                "eventType", "CHANGED",
                "actor", "Shift Lead Maria",
                "timestamp", "2026-12-12T06:05:00Z",
                "summary", "Incident resolved by Shift Lead Maria"
            ),
            Map.of(),
            null
        );
        Resource entry1 = mockResource(
            "entry-1",
            "/content/scada/incidents/inc-001/workflowHistory/entry-1",
            Map.of(
                "status", "OPEN",
                "action", "INCIDENT_OPENED",
                "eventType", "ADDED",
                "actor", "system",
                "timestamp", "2026-12-12T06:00:00Z",
                "summary", "Incident opened for COMP-04 (OPEN)"
            ),
            Map.of(),
            null
        );
        Resource historyFolder = mockResource(
            "workflowHistory",
            "/content/scada/incidents/inc-001/workflowHistory",
            Map.of(),
            Map.of("entry-2", entry2, "entry-1", entry1),
            null
        );

        Resource photoJcrContent = mockResource(
            "jcr:content",
            "/content/dam/scada/COMP-04/seal-photo.png/jcr:content",
            Map.of("jcr:mimeType", "image/png"),
            Map.of(),
            null
        );
        Resource photoFile = mockResource(
            "seal-photo.png",
            "/content/dam/scada/COMP-04/seal-photo.png",
            Map.of("jcr:primaryType", "nt:file"),
            Map.of("jcr:content", photoJcrContent),
            null
        );
        Resource pdfJcrContent = mockResource(
            "jcr:content",
            "/content/dam/scada/COMP-04/inspection-report.pdf/jcr:content",
            Map.of("jcr:mimeType", "application/pdf"),
            Map.of(),
            null
        );
        Resource pdfFile = mockResource(
            "inspection-report.pdf",
            "/content/dam/scada/COMP-04/inspection-report.pdf",
            Map.of("jcr:primaryType", "nt:file"),
            Map.of("jcr:content", pdfJcrContent),
            null
        );
        Resource damFolder = mockResource(
            "COMP-04",
            "/content/dam/scada/COMP-04",
            Map.of("jcr:primaryType", "sling:Folder"),
            Map.of("seal-photo.png", photoFile, "inspection-report.pdf", pdfFile),
            null
        );

        ResourceResolver resolver = (ResourceResolver) Proxy.newProxyInstance(
            ResourceResolver.class.getClassLoader(),
            new Class<?>[] {ResourceResolver.class},
            (proxy, method, args) -> {
                if ("getResource".equals(method.getName())) {
                    return "/content/dam/scada/COMP-04".equals(args[0]) ? damFolder : null;
                }
                throw new UnsupportedOperationException(method.getName());
            }
        );

        Resource incidentResource = mockResource(
            "inc-001",
            "/content/scada/incidents/inc-001",
            Map.of("assetId", "COMP-04", "status", "RESOLVED"),
            Map.of("workflowHistory", historyFolder),
            resolver
        );

        ScadaIncidentModel model = new ScadaIncidentModel();
        setField(model, "resource", incidentResource);
        setField(model, "assetId", "COMP-04");
        setField(model, "status", "RESOLVED");

        List<WorkflowAuditEntry> history = model.getWorkflowHistory();
        assertEquals(2, history.size());
        assertEquals("OPEN", history.get(0).getStatus());
        assertEquals("RESOLVED", history.get(1).getStatus());
        assertEquals("Shift Lead Maria", history.get(1).getActor());

        List<DamAssetItem> assets = model.getDamAssets();
        assertEquals(2, assets.size());
        assertEquals("inspection-report.pdf", assets.get(0).getName());
        assertTrue(assets.get(0).isPdf());
        assertFalse(assets.get(0).isImage());

        assertEquals("seal-photo.png", assets.get(1).getName());
        assertTrue(assets.get(1).isImage());
        assertFalse(assets.get(1).isPdf());
    }
}
