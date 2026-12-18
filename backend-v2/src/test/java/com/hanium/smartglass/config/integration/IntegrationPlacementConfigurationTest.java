package com.hanium.smartglass.config.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import com.hanium.smartglass.application.simulation.model.InspectionTarget;
import com.hanium.smartglass.application.simulation.model.SceneCondition;
import com.hanium.smartglass.application.simulation.model.SimulationRequest;
import com.hanium.smartglass.application.simulation.model.SimulationRobotType;
import com.hanium.smartglass.application.simulation.model.SimulationScenarioType;
import com.hanium.smartglass.application.simulation.model.SimulationSceneVersion;
import com.hanium.smartglass.application.simulation.port.out.PlacementValidationPort;
import com.hanium.smartglass.integration.simulation.client.PlacementValidationRestClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class IntegrationPlacementConfigurationTest {
    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withUserConfiguration(IntegrationPlacementConfiguration.class);

    @Test
    void defaultRemainsDisabledWithoutConstructingProtectedPlacementClient() {
        context.run(application -> {
            assertThat(application).hasNotFailed();
            assertThat(application.getBean(IntegrationPlacementProperties.class).enabled()).isFalse();
            assertThat(application.getBean(IntegrationPlacementProperties.class).executionEvidence().name())
                    .isEqualTo("UNADJUDICATED");
            assertThat(application.getBeansOfType(PlacementValidationPort.class)).isEmpty();
            assertThat(application.getBeansOfType(PlacementValidationRestClient.class)).isEmpty();
        });
    }

    @Test
    void independentOptInUsesExistingFactoryAndSpringClosesTheOwnedClient() {
        var reference = new AtomicReference<PlacementValidationRestClient>();
        enabled().run(application -> {
            assertThat(application).hasNotFailed();
            assertThat(application.getBeansOfType(PlacementValidationPort.class)).hasSize(1);
            assertThat(application.getEnvironment().getProperty("app.integrations.simulation.enabled"))
                    .isEqualTo("false");
            reference.set(application.getBean(PlacementValidationRestClient.class));
            assertThat(application.getBean(IntegrationPlacementProperties.class).toString())
                    .doesNotContain("synthetic-config-test-only");
        });
        // Client validates the fixed request locally before checking closed; this never opens a connection.
        assertThatThrownBy(() -> reference.get().validate(request()))
                .isInstanceOf(IllegalStateException.class).hasMessage("Placement transport is closed");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "app.integrations.placement.service-token=",
            "app.integrations.placement.base-url=http://127.0.0.1:8226",
            "app.integrations.placement.base-url=http://127.0.0.1:8900/arbitrary-path",
            "app.integrations.placement.connect-timeout=35s",
            "app.integrations.placement.read-timeout=0ms",
            "app.integrations.placement.execution-evidence=ACTUAL_VERIFIED"
    })
    void invalidEnabledConfigurationCannotSilentlyFallBack(String property) {
        enabled().withPropertyValues(property).run(application -> assertThat(application).hasFailed());
    }

    private ApplicationContextRunner enabled() {
        return context.withPropertyValues("app.integrations.placement.enabled=true",
                "app.integrations.placement.service-token=synthetic-config-test-only",
                "app.integrations.placement.base-url=http://127.0.0.1:18900");
    }

    private static SimulationRequest request() {
        return new SimulationRequest(UUID.randomUUID(), "config-test", "synthetic-equipment",
                SimulationScenarioType.CNC_SPINDLE_INSPECTION, SimulationSceneVersion.CNC_CELL_V1,
                SimulationRobotType.UR10E, InspectionTarget.SPINDLE_AREA, SceneCondition.NOMINAL);
    }
}
