package com.hanium.smartglass.integration.simulation.client;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.hanium.smartglass.application.simulation.model.PlacementValidationResult.ContractException;
import com.hanium.smartglass.integration.simulation.client.PlacementValidationResponseValidator.RequestContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

class PlacementValidationResponseValidatorTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Path ROOT = Path.of("..", "contracts", "placement-v2").toAbsolutePath().normalize();

    private static JsonNode manifest() throws IOException {
        return JSON.readTree(Files.readAllBytes(ROOT.resolve("expected.json")));
    }

    private static List<JsonNode> validateManifest(JsonNode manifest) throws IOException {
        assertEquals("2.0", manifest.path("contractVersion").stringValue());
        assertEquals("SYNTHETIC_CONTRACT_TEST_ONLY", manifest.path("fixtureOrigin").stringValue());
        JsonNode cases = manifest.path("cases");
        assertTrue(cases.isArray() && !cases.isEmpty());
        Set<String> ids = new HashSet<>();
        Set<Path> paths = new HashSet<>();
        List<JsonNode> result = new ArrayList<>();
        for (JsonNode entry : cases) {
            String id = text(entry, "id");
            assertFalse(id.isEmpty());
            assertTrue(ids.add(id), "Duplicate caseId");
            String relative = text(entry, "file");
            assertTrue(relative.matches("cases/[a-z0-9_]+\\.json"), "Unsafe fixture path");
            Path path = ROOT.resolve(relative).toRealPath();
            assertTrue(path.startsWith(ROOT.resolve("cases").toRealPath()));
            assertTrue(Files.isRegularFile(path));
            paths.add(path);
            String stage = text(entry, "stage");
            assertTrue(Set.of("RESULT", "BINDING").contains(stage));
            String verdict = text(entry, "verdict");
            assertTrue(Set.of("ACCEPT", "REJECT").contains(verdict));
            if (verdict.equals("ACCEPT")) {
                assertTrue(Set.of("MATCHED", "MISMATCH").contains(text(entry, "outcome")));
            }
            if (stage.equals("BINDING")) {
                context(entry.path("request"));
            } else {
                assertFalse(entry.has("request"));
            }
            result.add(entry);
        }
        Set<Path> inventory = new HashSet<>();
        try (var stream = Files.walk(ROOT.resolve("cases"))) {
            for (Path path : stream.filter(Files::isRegularFile).toList()) {
                inventory.add(path.toRealPath());
            }
        }
        assertEquals(inventory, paths, "Manifest must cover every raw fixture");
        return result;
    }

    private static String text(JsonNode node, String key) {
        assertTrue(node.path(key).isString(), "Manifest string required");
        return node.path(key).stringValue();
    }

    private static RequestContext context(JsonNode n) {
        assertTrue(n.isObject());
        assertEquals(Set.of("simulationRunId", "correlationId", "equipmentId", "scenarioType",
                "sceneVersion", "robotType", "inspectionTarget", "sceneCondition"),
                new HashSet<>(n.propertyNames()));
        return new RequestContext(text(n, "simulationRunId"), text(n, "correlationId"),
                text(n, "equipmentId"), text(n, "scenarioType"), text(n, "sceneVersion"),
                text(n, "robotType"), text(n, "inspectionTarget"), text(n, "sceneCondition"));
    }

    @Test
    void sharedGoldenContract() throws Exception {
        List<Map<String, Object>> records = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        for (JsonNode entry : validateManifest(manifest())) {
            String relative = text(entry, "file");
            byte[] raw = Files.readAllBytes(ROOT.resolve(relative));
            String verdict = "REJECT";
            String outcome = null;
            try {
                var result = PlacementValidationResponseValidator.decode(raw);
                if (text(entry, "stage").equals("BINDING")) {
                    result = PlacementValidationResponseValidator.validate(context(entry.get("request")), result);
                }
                verdict = "ACCEPT";
                outcome = result.validationOutcome();
            } catch (ContractException exception) {
                // Only a contract rejection is an expected negative verdict.
            }
            Map<String, Object> record = new LinkedHashMap<>();
            record.put("caseId", text(entry, "id"));
            record.put("stage", text(entry, "stage"));
            record.put("relativefile", relative);
            record.put("rawSha256", HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw)));
            record.put("verdict", verdict);
            record.put("outcome", outcome);
            records.add(record);
            String expectedVerdict = text(entry, "verdict");
            String expectedOutcome = expectedVerdict.equals("ACCEPT") ? text(entry, "outcome") : null;
            if (!expectedVerdict.equals(verdict) || !java.util.Objects.equals(expectedOutcome, outcome)) {
                errors.add(text(entry, "id"));
            }
        }
        String audit = System.getenv("PLACEMENT_V2_AUDIT_DIR");
        if (audit != null && !audit.isEmpty()) {
            Path directory = Path.of(audit);
            assertTrue(Files.isDirectory(directory));
            Files.writeString(directory.resolve("JAVA_GOLDEN_RESULTS.json"),
                    JSON.writerWithDefaultPrettyPrinter().writeValueAsString(
                            Map.of("contractVersion", "2.0", "records", records)) + "\n",
                    StandardCharsets.UTF_8);
        }
        assertEquals(List.of(), errors, "Golden contract mismatches");
    }

    @Test
    void rejectsUnsafeMissingDuplicateAndUnlistedManifestEntries() throws Exception {
        for (String invalid : List.of("../escape.json", "cases/../expected.json", "/tmp/absolute.json",
                "C:/absolute.json", "cases\\matched_nominal.json")) {
            JsonNode body = manifest();
            body.get("cases").get(0).asObject().put("file", invalid);
            assertThrows(AssertionError.class, () -> validateManifest(body));
        }
        JsonNode missing = manifest();
        missing.get("cases").get(0).asObject().put("file", "cases/missing.json");
        assertThrows(IOException.class, () -> validateManifest(missing));
        JsonNode duplicate = manifest();
        duplicate.get("cases").get(1).asObject().put("id", text(duplicate.get("cases").get(0), "id"));
        assertThrows(AssertionError.class, () -> validateManifest(duplicate));
        JsonNode unlisted = manifest();
        var array = unlisted.get("cases").asArray();
        for (int i = 0; i < array.size(); i++) {
            if (text(array.get(i), "id").equals("forged-matched")) {
                array.remove(i);
                break;
            }
        }
        assertThrows(AssertionError.class, () -> validateManifest(unlisted));
    }

    private static void paths(JsonNode node, String prefix, List<String> result) {
        for (String key : node.propertyNames()) {
            String path = prefix + "/" + key;
            result.add(path);
            if (node.get(key).isObject()) {
                paths(node.get(key), path, result);
            }
        }
    }

    @Test
    void everyKeyRequiredAndOnlyExplicitClosureNullAllowed() throws Exception {
        JsonNode base = JSON.readTree(Files.readAllBytes(ROOT.resolve("cases/matched_nominal.json")));
        List<String> paths = new ArrayList<>();
        paths(base, "", paths);
        for (String path : paths) {
            int slash = path.lastIndexOf('/');
            String parent = path.substring(0, slash);
            String key = path.substring(slash + 1);
            JsonNode missing = base.deepCopy();
            ((ObjectNode) missing.at(parent)).remove(key);
            assertThrows(ContractException.class,
                    () -> PlacementValidationResponseValidator.decode(JSON.writeValueAsBytes(missing)), path);
            if (!path.equals("/sceneIdentity/assetClosureSha256")) {
                JsonNode nullValue = base.deepCopy();
                ((ObjectNode) nullValue.at(parent)).putNull(key);
                assertThrows(ContractException.class,
                        () -> PlacementValidationResponseValidator.decode(JSON.writeValueAsBytes(nullValue)), path);
            }
        }
    }

    @Test
    void lowLevelFieldsAndSensitiveParserDetailsAreRejected() throws Exception {
        for (String field : List.of("pose", "joints", "script", "python", "command", "assetPath", "usdPath")) {
            ObjectNode body = JSON.readTree(Files.readAllBytes(ROOT.resolve("cases/matched_nominal.json"))).asObject();
            body.put(field, "SYNTHETIC_NOT_EXECUTED");
            assertThrows(ContractException.class,
                    () -> PlacementValidationResponseValidator.decode(JSON.writeValueAsBytes(body)));
        }
        String sentinel = "SYNTHETIC_CONTRACT_SENTINEL_NOT_A_CREDENTIAL";
        var failure = assertThrows(ContractException.class, () ->
                PlacementValidationResponseValidator.decode(("{\"correlationId\":\"" + sentinel)
                        .getBytes(StandardCharsets.UTF_8)));
        assertFalse(failure.getMessage().contains(sentinel));
        assertNull(failure.getCause());
    }
}

