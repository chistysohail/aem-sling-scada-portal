package com.scada.models;

/**
 * Immutable view object representing a single timestamped audit entry stored under
 * {@code <incident>/workflowHistory/<entry>}.
 */
public class WorkflowAuditEntry {

    private final String nodeName;
    private final String status;
    private final String action;
    private final String eventType;
    private final String actor;
    private final String timestamp;
    private final String summary;

    public WorkflowAuditEntry(
        String nodeName,
        String status,
        String action,
        String eventType,
        String actor,
        String timestamp,
        String summary
    ) {
        this.nodeName = nodeName == null ? "" : nodeName;
        this.status = status == null ? "" : status;
        this.action = action == null ? "" : action;
        this.eventType = eventType == null ? "" : eventType;
        this.actor = actor == null ? "" : actor;
        this.timestamp = timestamp == null ? "" : timestamp;
        this.summary = summary == null ? "" : summary;
    }

    public String getNodeName() {
        return nodeName;
    }

    public String getStatus() {
        return status;
    }

    public String getAction() {
        return action;
    }

    public String getEventType() {
        return eventType;
    }

    public String getActor() {
        return actor;
    }

    public String getTimestamp() {
        return timestamp;
    }

    public String getSummary() {
        return summary;
    }
}
