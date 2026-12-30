package com.algebra.lusql.harness.contract;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** P1.S1.T1: a Stage form with a missing or wrong field is rejected before any work starts. */
class StateStageContractTest {

    private static final String VALID = """
            {
              "id": "P4.S1",
              "goal": "Closed set of SQL types.",
              "agent": "storage-agent",
              "model": "light",
              "allowedFiles": ["src/main/java/com/algebra/lusql/catalog/Type.java"],
              "interface": "Type enum with accepts(Object)",
              "dependsOn": ["P0.S3"],
              "testCommand": "gradlew test --tests TypeTest",
              "outOfScope": "Coercion, comparisons, parsing.",
              "maxAttempts": 3,
              "timeLimitMinutes": 15
            }
            """;

    private static JsonObject valid() {
        return JsonParser.parseString(VALID).getAsJsonObject();
    }

    private static ContractException rejected(JsonObject form) {
        return assertThrows(ContractException.class, () -> StageContract.parse(form.toString()));
    }

    @Test
    void aCompleteFormIsAccepted() {
        StageContract form = StageContract.parse(VALID);
        assertEquals("P4.S1", form.id());
        assertEquals("Closed set of SQL types.", form.goal());
        assertEquals("storage-agent", form.agent());
        assertEquals(ModelTier.LIGHT, form.model());
        assertEquals(List.of("src/main/java/com/algebra/lusql/catalog/Type.java"), form.allowedFiles());
        assertEquals("Type enum with accepts(Object)", form.interfaceSpec());
        assertEquals(List.of("P0.S3"), form.dependsOn());
        assertEquals("gradlew test --tests TypeTest", form.testCommand());
        assertEquals("Coercion, comparisons, parsing.", form.outOfScope());
        assertEquals(3, form.maxAttempts());
        assertEquals(15, form.timeLimitMinutes());
    }

    @ParameterizedTest
    @ValueSource(strings = {"id", "goal", "agent", "model", "allowedFiles", "interface", "dependsOn",
            "testCommand", "outOfScope", "maxAttempts", "timeLimitMinutes"})
    void aFormWithAMissingFieldIsRejectedAndNamesTheField(String field) {
        JsonObject form = valid();
        form.remove(field);
        ContractException error = rejected(form);
        assertTrue(error.getMessage().contains("'" + field + "'"), error.getMessage());
    }

    @ParameterizedTest
    @ValueSource(strings = {"goal", "agent", "interface", "testCommand", "outOfScope"})
    void aBlankTextFieldIsRejected(String field) {
        JsonObject form = valid();
        form.addProperty(field, "   ");
        ContractException error = rejected(form);
        assertTrue(error.getMessage().contains("'" + field + "'"), error.getMessage());
    }

    @Test
    void anUnknownFieldIsRejectedSoTyposAreNotIgnored() {
        JsonObject form = valid();
        form.addProperty("testCommnd", "gradlew test");
        ContractException error = rejected(form);
        assertTrue(error.getMessage().contains("unknown field 'testCommnd'"), error.getMessage());
    }

    @Test
    void wrongTypesAreRejected() {
        JsonObject attemptsAsText = valid();
        attemptsAsText.addProperty("maxAttempts", "3");
        rejected(attemptsAsText);

        JsonObject attemptsFractional = valid();
        attemptsFractional.addProperty("maxAttempts", 2.5);
        rejected(attemptsFractional);

        JsonObject filesAsText = valid();
        filesAsText.addProperty("allowedFiles", "src/Main.java");
        rejected(filesAsText);

        JsonObject goalAsNumber = valid();
        goalAsNumber.addProperty("goal", 7);
        rejected(goalAsNumber);

        JsonObject numberInList = valid();
        JsonArray mixed = new JsonArray();
        mixed.add("P0.S3");
        mixed.add(5);
        numberInList.add("dependsOn", mixed);
        rejected(numberInList);
    }

    @ParameterizedTest
    @ValueSource(strings = {"P1S1", "p1.s1", "Stage 1", "P1.S1.T1", "P1.", "", " "})
    void aMalformedStageIdIsRejected(String id) {
        JsonObject form = valid();
        form.addProperty("id", id);
        rejected(form);
    }

    @Test
    void theFileListMustNotBeEmpty() {
        JsonObject form = valid();
        form.add("allowedFiles", new JsonArray());
        ContractException error = rejected(form);
        assertTrue(error.getMessage().contains("allowedFiles"), error.getMessage());
    }

    @ParameterizedTest
    @ValueSource(strings = {"../secret.txt", "src/../../x", "/etc/passwd", "C:/Windows/x", "src\\main\\X.java", "  "})
    void anAllowedFileOutsideTheProjectOrNotRelativeIsRejected(String path) {
        JsonObject form = valid();
        JsonArray files = new JsonArray();
        files.add(path);
        form.add("allowedFiles", files);
        rejected(form);
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 0, 4, 10})
    void theAttemptLimitMustBeBetweenOneAndThree(int attempts) {
        JsonObject form = valid();
        form.addProperty("maxAttempts", attempts);
        ContractException error = rejected(form);
        assertTrue(error.getMessage().contains("maxAttempts"), error.getMessage());
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3})
    void anAttemptLimitOfOneToThreeIsAccepted(int attempts) {
        JsonObject form = valid();
        form.addProperty("maxAttempts", attempts);
        assertEquals(attempts, StageContract.parse(form.toString()).maxAttempts());
    }

    @Test
    void theTimeLimitMustBeAtLeastOneMinute() {
        JsonObject form = valid();
        form.addProperty("timeLimitMinutes", 0);
        rejected(form);
    }

    @Test
    void dependsOnMayBeEmptyButItsEntriesMustBeValidAndDifferent() {
        JsonObject none = valid();
        none.add("dependsOn", new JsonArray());
        assertEquals(List.of(), StageContract.parse(none.toString()).dependsOn());

        JsonObject badId = valid();
        JsonArray bad = new JsonArray();
        bad.add("phase one");
        badId.add("dependsOn", bad);
        rejected(badId);

        JsonObject itself = valid();
        JsonArray self = new JsonArray();
        self.add("P4.S1");
        itself.add("dependsOn", self);
        assertTrue(rejected(itself).getMessage().contains("Stage itself"));

        JsonObject twice = valid();
        JsonArray both = new JsonArray();
        both.add("P0.S3");
        both.add("P0.S3");
        twice.add("dependsOn", both);
        rejected(twice);
    }

    @Test
    void anUnknownModelTierIsRejectedAndLetterCaseDoesNotMatter() {
        JsonObject huge = valid();
        huge.addProperty("model", "huge");
        rejected(huge);

        JsonObject upper = valid();
        upper.addProperty("model", "Strong");
        assertEquals(ModelTier.STRONG, StageContract.parse(upper.toString()).model());
    }

    @ParameterizedTest
    @ValueSource(strings = {"not json", "", "[]", "{", "42", "null"})
    void textThatIsNotOneJsonObjectIsRejected(String text) {
        assertThrows(ContractException.class, () -> StageContract.parse(text));
    }

    @Test
    void aFormBuiltInCodeIsCheckedToo() {
        assertThrows(ContractException.class, () -> new StageContract("P4.S1", "goal", "agent", null,
                List.of("a.txt"), "i", List.of(), "cmd", "none", 3, 10));
        assertDoesNotThrow(() -> new StageContract("P4.S1", "goal", "agent", ModelTier.MID,
                List.of("a.txt"), "i", List.of(), "cmd", "none", 3, 10));
    }

    @Test
    void aFormCanBeLoadedFromAFile(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("P4.S1.json");
        Files.writeString(file, VALID, StandardCharsets.UTF_8);
        assertEquals("P4.S1", StageContract.load(file).id());
    }

    @Test
    void loadingAMissingFileFails(@TempDir Path dir) {
        assertThrows(NoSuchFileException.class, () -> StageContract.load(dir.resolve("none.json")));
    }
}
