package com.scada.models;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import org.apache.sling.api.resource.Resource;
import org.apache.sling.api.resource.ResourceResolver;
import org.apache.sling.api.resource.ValueMap;
import org.apache.sling.models.annotations.Default;
import org.apache.sling.models.annotations.DefaultInjectionStrategy;
import org.apache.sling.models.annotations.Exporter;
import org.apache.sling.models.annotations.Model;
import org.apache.sling.models.annotations.injectorspecific.Self;
import org.apache.sling.models.annotations.injectorspecific.ValueMapValue;

@Model(
    adaptables = Resource.class,
    resourceType = "scada/components/incident",
    defaultInjectionStrategy = DefaultInjectionStrategy.OPTIONAL
)
@Exporter(name = "jackson", extensions = "json")
public class ScadaIncidentModel {

    public static final String DAM_ROOT = "/content/dam/scada";
    public static final String WORKFLOW_HISTORY_NODE = "workflowHistory";

    @Self
    private Resource resource;

    @ValueMapValue
    private String assetId;

    @ValueMapValue
    private String severity;

    @ValueMapValue
    private String alertMessage;

    @ValueMapValue
    private String aiSop;

    @ValueMapValue
    @Default(values = "OPEN")
    private String status;

    @ValueMapValue
    @Default(values = "")
    private String dispatchedTo;

    @ValueMapValue
    @Default(values = "")
    private String resolvedBy;

    public String getAssetId() {
        return assetId;
    }

    public String getSeverity() {
        return severity;
    }

    public String getAlertMessage() {
        return alertMessage;
    }

    public String getAiSop() {
        return aiSop;
    }

    public String getStatus() {
        return (status == null || status.isBlank()) ? "OPEN" : status;
    }

    public String getDispatchedTo() {
        return dispatchedTo == null ? "" : dispatchedTo;
    }

    public String getResolvedBy() {
        return resolvedBy == null ? "" : resolvedBy;
    }

    public boolean isDispatched() {
        return "DISPATCHED".equalsIgnoreCase(getStatus());
    }

    public boolean isResolved() {
        return "RESOLVED".equalsIgnoreCase(getStatus());
    }

    public String getPriorityLevel() {
        if ("CRITICAL".equalsIgnoreCase(severity)) {
            return "P1 - IMMEDIATE DISPATCH";
        }
        if ("WARNING".equalsIgnoreCase(severity)) {
            return "P2 - SCHEDULED CHECK";
        }
        return "P3 - NORMAL";
    }

    public boolean isEscalated() {
        return "CRITICAL".equalsIgnoreCase(severity);
    }

    public String getDamFolderPath() {
        if (assetId == null || assetId.isBlank()) {
            return "";
        }
        String sanitized = assetId.trim().replaceAll("[^A-Za-z0-9_-]", "_");
        return DAM_ROOT + "/" + sanitized;
    }

    public List<WorkflowAuditEntry> getWorkflowHistory() {
        if (resource == null) {
            return Collections.emptyList();
        }
        Resource historyFolder = resource.getChild(WORKFLOW_HISTORY_NODE);
        if (historyFolder == null) {
            return Collections.emptyList();
        }
        List<WorkflowAuditEntry> entries = new ArrayList<>();
        for (Resource child : historyFolder.getChildren()) {
            String name = child.getName();
            if (name == null || name.startsWith("jcr:") || name.startsWith("rep:")) {
                continue;
            }
            ValueMap vm = child.getValueMap();
            entries.add(new WorkflowAuditEntry(
                name,
                vm.get("status", ""),
                vm.get("action", ""),
                vm.get("eventType", ""),
                vm.get("actor", ""),
                vm.get("timestamp", ""),
                vm.get("summary", "")
            ));
        }
        entries.sort(Comparator.comparing(WorkflowAuditEntry::getTimestamp)
            .thenComparing(WorkflowAuditEntry::getNodeName));
        return entries;
    }

    public List<DamAssetItem> getDamAssets() {
        if (resource == null) {
            return Collections.emptyList();
        }
        String folderPath = getDamFolderPath();
        if (folderPath.isBlank()) {
            return Collections.emptyList();
        }
        ResourceResolver resolver = resource.getResourceResolver();
        if (resolver == null) {
            return Collections.emptyList();
        }
        Resource damFolder = resolver.getResource(folderPath);
        if (damFolder == null) {
            return Collections.emptyList();
        }
        List<DamAssetItem> assets = new ArrayList<>();
        for (Resource child : damFolder.getChildren()) {
            String name = child.getName();
            if (name == null || name.startsWith("jcr:") || name.startsWith("rep:")) {
                continue;
            }
            ValueMap childProps = child.getValueMap();
            String primaryType = childProps.get("jcr:primaryType", "");
            Resource jcrContent = child.getChild("jcr:content");
            if (!"nt:file".equals(primaryType) && jcrContent == null) {
                continue;
            }
            String mimeType = "";
            if (jcrContent != null) {
                mimeType = jcrContent.getValueMap().get("jcr:mimeType", "");
            }
            assets.add(new DamAssetItem(name, child.getPath(), mimeType));
        }
        assets.sort(Comparator.comparing(DamAssetItem::getName, String.CASE_INSENSITIVE_ORDER));
        return assets;
    }
}
