package com.scada.models;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import org.junit.jupiter.api.Test;

class ScadaIncidentModelTest {

    private static void setField(Object target, String name, String value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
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
}
