package com.frontline.tickets.utils;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/**
 * Loads JSON test data fixtures and environment property files from test classpath resources.
 */
public final class TestDataReader {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private TestDataReader() {
    }

    public static JsonNode readJson(String resourcePath) {
        try (InputStream stream = TestDataReader.class.getClassLoader().getResourceAsStream(resourcePath)) {
            if (stream == null) {
                throw new IllegalStateException("Test data resource not found on classpath: " + resourcePath);
            }
            return MAPPER.readTree(stream);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to parse JSON resource: " + resourcePath, e);
        }
    }

    public static <T> T toRecord(JsonNode node, Class<T> targetType) {
        try {
            return MAPPER.treeToValue(node, targetType);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to convert JSON node to " + targetType.getSimpleName(), e);
        }
    }

    public static String toJsonString(JsonNode node) {
        return node.toString();
    }

    public static Properties loadProperties(String resourcePath) {
        Properties props = new Properties();
        try (InputStream stream = TestDataReader.class.getClassLoader().getResourceAsStream(resourcePath)) {
            if (stream != null) {
                props.load(stream);
            }
            return props;
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load properties resource: " + resourcePath, e);
        }
    }
}
