package com.scada.listeners;

import java.time.Clock;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import org.apache.sling.api.resource.LoginException;
import org.apache.sling.api.resource.PersistenceException;
import org.apache.sling.api.resource.Resource;
import org.apache.sling.api.resource.ResourceResolver;
import org.apache.sling.api.resource.ResourceResolverFactory;
import org.apache.sling.api.resource.ValueMap;
import org.apache.sling.api.resource.observation.ResourceChange;
import org.apache.sling.api.resource.observation.ResourceChangeListener;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

/**
 * OSGi {@link ResourceChangeListener} that observes SCADA incident lifecycle transitions
 * ({@code OPEN -> DISPATCHED -> RESOLVED}) under {@code /content/scada/incidents} and writes
 * immutable, timestamped audit log nodes under {@code <incident>/workflowHistory/}.
 */
@Component(
    service = ResourceChangeListener.class,
    immediate = true,
    property = {
        ResourceChangeListener.PATHS + "=/content/scada/incidents",
        ResourceChangeListener.CHANGES + "=ADDED",
        ResourceChangeListener.CHANGES + "=CHANGED",
        "service.description=SCADA Incident Workflow Audit Trail ResourceChangeListener"
    }
)
public class ScadaWorkflowAuditListener implements ResourceChangeListener {

    private static final Logger LOG = Logger.getLogger(ScadaWorkflowAuditListener.class.getName());

    static final String ENV_RUN_MODE = "SCADA_RUN_MODE";
    public static final String SUBSERVICE_NAME = "scada-workflow-service";
    public static final String WORKFLOW_HISTORY_NODE = "workflowHistory";

    private static final Pattern INCIDENT_PATH_PATTERN =
        Pattern.compile("^/content/scada/incidents/[A-Za-z0-9_-]+$");

    private final AtomicInteger sequence = new AtomicInteger(0);
    private final Function<String, String> envProvider;
    private final Clock clock;

    @Reference
    private ResourceResolverFactory resolverFactory;

    public ScadaWorkflowAuditListener() {
        this(null, System::getenv, Clock.systemUTC());
    }

    ScadaWorkflowAuditListener(
        ResourceResolverFactory resolverFactory,
        Function<String, String> envProvider,
        Clock clock
    ) {
        this.resolverFactory = resolverFactory;
        this.envProvider = envProvider;
        this.clock = clock;
    }

    @Override
    public void onChange(List<ResourceChange> changes) {
        if (changes == null || changes.isEmpty()) {
            return;
        }
        String runMode = envProvider.apply(ENV_RUN_MODE);
        if (runMode != null && "publish".equalsIgnoreCase(runMode.trim())) {
            return;
        }

        // Only process direct incident nodes (ignores /workflowHistory/* to prevent recursion)
        Map<String, ResourceChange.ChangeType> incidentChanges = new LinkedHashMap<>();
        for (ResourceChange change : changes) {
            if (change == null) {
                continue;
            }
            String path = change.getPath();
            if (isTrackedIncidentPath(path)) {
                incidentChanges.put(path, change.getType());
            }
        }
        if (incidentChanges.isEmpty()) {
            return;
        }
        if (resolverFactory == null) {
            LOG.warning("ResourceResolverFactory unavailable; skipping workflow audit logging.");
            return;
        }

        recordAuditEntries(incidentChanges);
    }

    private synchronized void recordAuditEntries(Map<String, ResourceChange.ChangeType> incidentChanges) {
        Map<String, Object> authInfo = Collections.singletonMap(
            ResourceResolverFactory.SUBSERVICE,
            SUBSERVICE_NAME
        );
        try (ResourceResolver resolver = resolverFactory.getServiceResourceResolver(authInfo)) {
            boolean modified = false;
            for (Map.Entry<String, ResourceChange.ChangeType> entry : incidentChanges.entrySet()) {
                if (appendAuditEntryIfChanged(resolver, entry.getKey(), entry.getValue())) {
                    modified = true;
                }
            }
            if (modified) {
                resolver.commit();
            }
        } catch (LoginException e) {
            LOG.log(
                Level.WARNING,
                "Failed to acquire service ResourceResolver for subservice '" + SUBSERVICE_NAME
                    + "'. Verify ServiceUserMapperImpl configuration.",
                e
            );
        } catch (PersistenceException e) {
            LOG.log(Level.WARNING, "Failed to persist workflowHistory audit node.", e);
        }
    }

    private boolean appendAuditEntryIfChanged(
        ResourceResolver resolver,
        String incidentPath,
        ResourceChange.ChangeType changeType
    ) throws PersistenceException {
        Resource incidentResource = resolver.getResource(incidentPath);
        if (incidentResource == null) {
            return false;
        }

        ValueMap props = incidentResource.getValueMap();
        String assetId = props.get("assetId", "").trim();
        String rawStatus = props.get("status", "OPEN");
        String status = (rawStatus == null || rawStatus.isBlank())
            ? "OPEN"
            : rawStatus.trim().toUpperCase(Locale.ROOT);
        String dispatchedTo = props.get("dispatchedTo", "").trim();
        String resolvedBy = props.get("resolvedBy", "").trim();

        String action;
        String actor;
        String summary;
        if ("RESOLVED".equals(status)) {
            action = "INCIDENT_RESOLVED";
            actor = resolvedBy.isBlank() ? "operator" : resolvedBy;
            summary = "Incident resolved by " + actor;
        } else if ("DISPATCHED".equals(status)) {
            action = "CREW_DISPATCHED";
            actor = dispatchedTo.isBlank() ? "field-crew" : dispatchedTo;
            summary = "Field crew dispatched: " + actor;
        } else {
            action = "INCIDENT_OPENED";
            actor = "system";
            summary = assetId.isBlank()
                ? "Incident opened with status " + status
                : "Incident opened for " + assetId + " (" + status + ")";
        }

        Resource historyFolder = incidentResource.getChild(WORKFLOW_HISTORY_NODE);
        if (historyFolder == null) {
            Map<String, Object> folderProps = new LinkedHashMap<>();
            folderProps.put("jcr:primaryType", "nt:unstructured");
            historyFolder = resolver.create(incidentResource, WORKFLOW_HISTORY_NODE, folderProps);
        } else if (isDuplicateOfLatestEntry(historyFolder, status, actor)) {
            return false;
        }

        Instant now = Instant.now(clock);
        int seq = sequence.incrementAndGet() % 1000;
        String entryName = String.format("entry-%d-%03d", now.toEpochMilli(), seq);

        Map<String, Object> auditProps = new LinkedHashMap<>();
        auditProps.put("jcr:primaryType", "nt:unstructured");
        auditProps.put("status", status);
        auditProps.put("action", action);
        auditProps.put("eventType", changeType == null ? "CHANGED" : changeType.name());
        auditProps.put("actor", actor);
        auditProps.put("timestamp", now.toString());
        auditProps.put("summary", summary);

        resolver.create(historyFolder, entryName, auditProps);
        return true;
    }

    private static boolean isDuplicateOfLatestEntry(Resource historyFolder, String status, String actor) {
        Resource latest = null;
        String latestKey = "";
        for (Resource child : historyFolder.getChildren()) {
            String name = child.getName();
            if (name == null || name.startsWith("jcr:") || name.startsWith("rep:")) {
                continue;
            }
            String ts = child.getValueMap().get("timestamp", "");
            String key = ts + "|" + name;
            if (latest == null || key.compareTo(latestKey) > 0) {
                latest = child;
                latestKey = key;
            }
        }
        if (latest == null) {
            return false;
        }
        ValueMap latestProps = latest.getValueMap();
        String prevStatus = latestProps.get("status", "");
        String prevActor = latestProps.get("actor", "");
        return status.equalsIgnoreCase(prevStatus) && actor.equals(prevActor);
    }

    static boolean isTrackedIncidentPath(String path) {
        return path != null && INCIDENT_PATH_PATTERN.matcher(path).matches();
    }
}
