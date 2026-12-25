package com.supermarket.platform;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * The web client's types are generated from docs/openapi.json. When this fails because you changed the API on purpose, run
 * {@code mvn verify -Dit.test=ApiDocumentIT -DupdateApiDocument=true}, then {@code npm run generate} in web.
 */
class ApiDocumentIT extends IntegrationTest {

    private static final Path DOCUMENT = Path.of("../docs/openapi.json");

    @Autowired
    private MockMvc mvc;

    @Test
    void theCommittedDocumentMatchesTheApi() throws Exception {
        String raw = mvc.perform(MockMvcRequestBuilders.get("/v3/api-docs")).andReturn().getResponse().getContentAsString();
        var mapper = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT, SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS).build();
        String current = mapper.writeValueAsString(mapper.readValue(raw, java.util.TreeMap.class)) + "\n";
        if (Boolean.getBoolean("updateApiDocument")) {
            Files.writeString(DOCUMENT, current);
        }
        assertThat(mapper.readTree(current)).isEqualTo(mapper.readTree(Files.readString(DOCUMENT)));
    }
}
