package com.doublez.pocketmindserver.ai.application.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class A2uiChoiceCardToolSetTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final A2uiChoiceCardToolSet toolSet = new A2uiChoiceCardToolSet(objectMapper);

    @Test
    void renderChoiceCard_includesSubmitAndRegenerateButtons() throws Exception {
        String json = toolSet.renderChoiceCard("周末去哪", List.of(
                new A2uiChoiceCardToolSet.ChoiceCardItem("公园", "适合遛娃")));

        JsonNode components = objectMapper.readTree(json).get(1).get("updateComponents").get("components");

        JsonNode submitAction = findComponent(components, "submitButton").get("action").get("event");
        assertThat(submitAction.get("name").asText()).isEqualTo("submit_choice");
        assertThat(submitAction.get("context").has("selected")).isTrue();

        JsonNode regenerateAction = findComponent(components, "regenerateButton").get("action").get("event");
        assertThat(regenerateAction.get("name").asText()).isEqualTo("regenerate_choices");
        assertThat(regenerateAction.has("context")).isFalse();
    }

    private JsonNode findComponent(JsonNode components, String id) {
        for (JsonNode component : components) {
            if (id.equals(component.get("id").asText())) {
                return component;
            }
        }
        throw new AssertionError("component not found: " + id);
    }
}
