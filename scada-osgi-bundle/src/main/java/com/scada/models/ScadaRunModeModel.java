package com.scada.models;

import java.util.function.Function;
import org.apache.sling.api.resource.Resource;
import org.apache.sling.models.annotations.DefaultInjectionStrategy;
import org.apache.sling.models.annotations.Model;

/**
 * Exposes the active AEM-style run mode ({@code author} or {@code publish}) to HTL templates
 * without polluting {@link ScadaIncidentModel}'s {@code .model.json} schema.
 */
@Model(
    adaptables = Resource.class,
    defaultInjectionStrategy = DefaultInjectionStrategy.OPTIONAL
)
public class ScadaRunModeModel {

    static final String ENV_RUN_MODE = "SCADA_RUN_MODE";

    private final Function<String, String> envProvider;

    public ScadaRunModeModel() {
        this(System::getenv);
    }

    ScadaRunModeModel(Function<String, String> envProvider) {
        this.envProvider = envProvider;
    }

    public String getRunMode() {
        String configured = envProvider.apply(ENV_RUN_MODE);
        if (configured == null || configured.isBlank()) {
            return "author";
        }
        return configured.trim().toLowerCase();
    }

    public boolean isPublishMode() {
        return "publish".equalsIgnoreCase(getRunMode());
    }

    public boolean isAuthorMode() {
        return !isPublishMode();
    }
}
