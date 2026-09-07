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
    void renderChoiceCard_emitsOneCustomPocketChoiceCard() throws Exception {
        String json = toolSet.renderChoiceCard("周末去哪", List.of(
                new A2uiChoiceCardToolSet.ChoiceCardItem("公园", "适合遛娃")));

        JsonNode root = objectMapper.readTree(json).get(1).get("updateComponents")
                .get("components").get(0);

        assertThat(objectMapper.readTree(json).get(0).get("createSurface")
                .get("catalogId").asText())
                .isEqualTo("https://pocketmind.app/a2ui/catalogs/pocketmind/v1.json");
        assertThat(root.get("id").asText()).isEqualTo("root");
        assertThat(root.get("component").asText()).isEqualTo("PocketChoiceCard");
        assertThat(root.get("title").asText()).isEqualTo("周末去哪");
        assertThat(root.get("items").get(0).get("value").asText()).isEqualTo("公园");
        assertThat(root.get("items").get(0).get("title").asText()).isEqualTo("公园");
        assertThat(root.get("items").get(0).get("description").asText()).isEqualTo("适合遛娃");
    }
}
