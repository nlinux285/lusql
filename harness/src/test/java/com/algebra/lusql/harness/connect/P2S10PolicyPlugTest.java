package com.algebra.lusql.harness.connect;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.harness.policy.ActionClass;
import com.algebra.lusql.harness.policy.PolicyEngine;
import com.algebra.lusql.harness.policy.ProposedAction;
import com.algebra.lusql.harness.runtime.ActionException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class P2S10PolicyPlugTest {

    @TempDir
    Path tempDir;

    private static ActionClass read(String target) {
        return new PolicyEngine().classify(new ProposedAction(ProposedAction.Kind.READ_FILE, target));
    }

    @Test
    void ordinaryCodeFileWithSecretInNameIsAllowed() {
        assertEquals(ActionClass.AUTO, read("src/main/java/x/SecretRedactor.java"));
    }

    @Test
    void realSecretsAreDenied() {
        assertEquals(ActionClass.DENY, read("config/secret.json"));
        assertEquals(ActionClass.DENY, read("secrets/key.txt"));
        assertEquals(ActionClass.DENY, read("a.secret"));
        assertEquals(ActionClass.DENY, read(".env"));
        assertEquals(ActionClass.DENY, read("keys/id_rsa"));
    }

    @Test
    void gatewayWritesAndReadsAllowedFiles() throws Exception {
        GatewayFiles files = GatewayFiles.forPatterns(tempDir, "agent-x", List.of("src/**"));
        files.write("src/a.txt", "hello policy");
        assertTrue(Files.exists(tempDir.resolve("src/a.txt")), "src/a.txt must be created");
        String text = files.read("src/a.txt");
        assertTrue(text.contains("hello policy"), "read must give the text back, got: " + text);
        files.write("src/SecretRedactor.java", "class SecretRedactor {}");
        assertTrue(Files.exists(tempDir.resolve("src/SecretRedactor.java")), "SecretRedactor.java must be created");
    }

    @Test
    void gatewayRefusesSecrets() throws Exception {
        GatewayFiles files = GatewayFiles.forPatterns(tempDir, "agent-x", List.of("src/**"));
        assertThrows(ActionException.class, () -> files.read(".env"));
        assertThrows(ActionException.class, () -> files.write("src/credentials.txt", "x"));
        assertFalse(Files.exists(tempDir.resolve("src/credentials.txt")), "credentials file must not be created");
    }

    @Test
    void gatewayExistsFollowsThePolicy() throws Exception {
        GatewayFiles files = GatewayFiles.forPatterns(tempDir, "agent-x", List.of("src/**"));
        files.write("src/a.txt", "hello");
        Files.writeString(tempDir.resolve(".env"), "KEY=1");
        assertTrue(files.exists("src/a.txt"), "src/a.txt must exist");
        assertFalse(files.exists(".env"), ".env must be hidden by the policy");
    }
}
