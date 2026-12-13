package com.thonbecker.bibleverse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cloud.function.adapter.aws.AWSLambdaUtils;
import org.springframework.cloud.function.context.FunctionCatalog;
import org.springframework.cloud.function.context.catalog.SimpleFunctionRegistry.FunctionInvocationWrapper;
import org.springframework.cloud.function.json.JsonMapper;
import org.springframework.messaging.Message;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties = "spring.cloud.function.definition=randomBibleVerseHandler")
class RandomVerseFunctionInvokerTests {
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    @Autowired
    private FunctionCatalog functionCatalog;

    @Autowired
    private JsonMapper jsonMapper;

    @Test
    void handlesApiGatewayV2EventWithAndWithoutVersionsQueryParam() throws Exception {
        FunctionInvocationWrapper function = functionCatalog.lookup("randomBibleVerseHandler", "application/json");

        String defaultEvent = """
                {"version":"2.0","routeKey":"GET /","rawPath":"/","rawQueryString":"","headers":{}}
                """;
        JsonNode defaultBody = invokeApiGateway(function, defaultEvent);
        assertTrue(defaultBody.get("text").has("BSB"));
        assertTrue(defaultBody.get("text").has("ASV"));
        assertTrue(defaultBody.get("text").has("FBV"));
        assertTrue(defaultBody.get("text").has("Greek"));

        String filteredEvent = """
                {"version":"2.0","routeKey":"GET /","rawPath":"/","rawQueryString":"versions=WEB,FBV,Greek","queryStringParameters":{"versions":"WEB,FBV,Greek"},"headers":{}}
                """;
        JsonNode filteredBody = invokeApiGateway(function, filteredEvent);
        assertFalse(filteredBody.get("text").has("BSB"));
        assertFalse(filteredBody.get("text").has("ASV"));
        assertTrue(filteredBody.get("text").has("FBV"));
        assertTrue(filteredBody.get("text").has("Greek"));
    }

    private JsonNode invokeApiGateway(FunctionInvocationWrapper function, String eventJson) throws Exception {
        Message<byte[]> request = AWSLambdaUtils.generateMessage(
                eventJson.getBytes(StandardCharsets.UTF_8), function.getInputType(), function.isSupplier(), jsonMapper);
        Object result = function.apply(request);
        byte[] output = AWSLambdaUtils.generateOutputFromObject(request, result, jsonMapper, function.getOutputType());
        JsonNode envelope = OBJECT_MAPPER.readTree(output);
        assertEquals(200, envelope.get("statusCode").asInt());
        return OBJECT_MAPPER.readTree(envelope.get("body").asString());
    }
}
