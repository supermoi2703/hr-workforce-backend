package com.hrmworkforce.backend.infrastructure.storage;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StoragePropertiesTest {

    @Test
    void disabledNeedsNoConnectionSettingsAndUsesDefaults() {
        var properties = new StorageProperties(false, null, null, null, null, null, null, null, null, false);

        assertThat(properties.pathStyle()).isTrue();
        assertThat(properties.presignTtl()).isEqualTo(StorageProperties.DEFAULT_PRESIGN_TTL);
    }

    @Test
    void enabledRequiresConnectionSettings() {
        assertThatThrownBy(() -> new StorageProperties(
                true, "http://localhost:9000", null, "us-east-1", "key", "secret", " ", null, null, false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("app.storage.bucket");
    }

    @Test
    void publicEndpointDefaultsToEndpoint() {
        var properties = new StorageProperties(
                true, "http://localhost:9000", "", "us-east-1", "key", "secret", "hrm-files", null, null, false);

        assertThat(properties.publicEndpoint()).isEqualTo("http://localhost:9000");
    }

    @Test
    void presignTtlMustBePositive() {
        assertThatThrownBy(() -> new StorageProperties(
                false, null, null, null, null, null, null, null, Duration.ZERO, false))
                .isInstanceOf(IllegalStateException.class);
    }
}
