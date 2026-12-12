package com.scada.models;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ScadaRunModeModelTest {

    @Test
    void defaultsToAuthorModeWhenUnset() {
        ScadaRunModeModel model = new ScadaRunModeModel(key -> null);

        assertEquals("author", model.getRunMode());
        assertTrue(model.isAuthorMode());
        assertFalse(model.isPublishMode());
    }

    @Test
    void detectsPublishMode() {
        ScadaRunModeModel model = new ScadaRunModeModel(key -> "publish");

        assertEquals("publish", model.getRunMode());
        assertTrue(model.isPublishMode());
        assertFalse(model.isAuthorMode());
    }

    @Test
    void normalizesAuthorModeCaseAndWhitespace() {
        ScadaRunModeModel model = new ScadaRunModeModel(key -> "  AUTHOR ");

        assertEquals("author", model.getRunMode());
        assertTrue(model.isAuthorMode());
        assertFalse(model.isPublishMode());
    }
}
