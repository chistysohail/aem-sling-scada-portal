package com.scada.models;

import org.apache.sling.api.resource.Resource;
import org.apache.sling.models.annotations.Default;
import org.apache.sling.models.annotations.DefaultInjectionStrategy;
import org.apache.sling.models.annotations.Exporter;
import org.apache.sling.models.annotations.Model;
import org.apache.sling.models.annotations.injectorspecific.ValueMapValue;

@Model(
    adaptables = Resource.class,
    resourceType = "scada/components/incident",
    defaultInjectionStrategy = DefaultInjectionStrategy.OPTIONAL
)
@Exporter(name = "jackson", extensions = "json")
public class ScadaIncidentModel {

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

    public boolean isDispatched() {
        return "DISPATCHED".equalsIgnoreCase(getStatus());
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
}
