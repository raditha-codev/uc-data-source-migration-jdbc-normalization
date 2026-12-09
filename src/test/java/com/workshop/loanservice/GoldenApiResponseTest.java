package com.workshop.loanservice;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Replays the requests in {@code golden/manifest.tsv} and compares status and body with the responses
 * the legacy-table implementation returned. Numbers compare by value: the modern DECIMAL columns
 * return {@code 285000.00} where the legacy string {@code "285,000"} rendered as {@code 285000}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@AutoConfigureTestDatabase
class GoldenApiResponseTest {

    private static final ObjectMapper JSON = new ObjectMapper()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);

    /** Equal when both are numbers with the same value, otherwise defer to JsonNode equality. */
    private static final Comparator<JsonNode> NUMERIC_VALUE = (a, b) -> {
        if (a.isNumber() && b.isNumber()) {
            return a.decimalValue().compareTo(b.decimalValue());
        }
        return a.equals(b) ? 0 : 1;
    };

    @Autowired
    private MockMvc mvc;

    @TestFactory
    Stream<DynamicTest> responsesMatchLegacyBaseline() throws IOException {
        return manifest().map(line -> {
            String[] cols = line.split("\t");
            return DynamicTest.dynamicTest(cols[0], () -> {
                MvcResult result = mvc.perform(get(cols[0])).andReturn();
                assertThat(result.getResponse().getStatus()).as("status").isEqualTo(Integer.parseInt(cols[1]));
                JsonNode expected = JSON.readTree(read("golden/" + cols[2]));
                JsonNode actual = JSON.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
                assertThat(actual.equals(NUMERIC_VALUE, expected))
                        .as("body of %s%nexpected: %s%nactual:   %s", cols[0], expected, actual)
                        .isTrue();
            });
        });
    }

    private static Stream<String> manifest() throws IOException {
        return read("golden/manifest.tsv").lines().filter(l -> !l.isBlank() && !l.startsWith("#"));
    }

    private static String read(String path) throws IOException {
        try (InputStream in = new ClassPathResource(path).getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
