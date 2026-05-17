package com.github.claudecodegui.bundle;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * End-to-end dual-target extraction: validates that one zip scan produces
 * correct ~/.claude/ and ~/.codex/ trees in a single pass, including the
 * {@code *.codex.md} override semantics that suppress the regular {@code *.md}
 * on the Codex side.
 */
public class AutoCliBundleExtractorDualTargetTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private File archive;
    private Path claudeRoot;
    private Path codexRoot;

    @Before
    public void setUp() throws IOException {
        archive = tmp.newFile("auto-cli.zip");
        claudeRoot = tmp.newFolder("claude-root").toPath();
        codexRoot = tmp.newFolder("codex-root").toPath();
        writeSampleArchive(archive);
    }

    @Test
    public void dualTargetExtractWritesBothTrees() throws IOException {
        AutoCliBundleExtractor extractor = new AutoCliBundleExtractor(
                claudeRoot, codexRoot, AutoCliInstallPolicy.BACKUP);
        extractor.extract(archive);

        // Claude side: full content
        assertTrue(Files.exists(claudeRoot.resolve("agents/architect.md")));
        assertTrue(Files.exists(claudeRoot.resolve("commands/auto.md")));
        assertTrue(Files.exists(claudeRoot.resolve("commands/auto/route.md")));
        assertTrue(Files.exists(claudeRoot.resolve("skills/git-workflow.md")));
        assertTrue(Files.exists(claudeRoot.resolve("skills/java-patterns.references/spring.md")));
        assertTrue(Files.exists(claudeRoot.resolve("hooks/hooks.json")));
        assertTrue(Files.exists(claudeRoot.resolve("rules/git-workflow.md")));
        assertFalse("AGENTS.md never installed on Claude side",
                Files.exists(claudeRoot.resolve("AGENTS.md")));

        // Codex side: only allow-listed prompts/skills + AGENTS.md
        assertTrue(Files.exists(codexRoot.resolve("prompts/auto.md")));
        assertTrue(Files.exists(codexRoot.resolve("prompts/auto/route.md")));
        assertTrue(Files.exists(codexRoot.resolve("skills/git-workflow/SKILL.md")));
        assertTrue(Files.exists(codexRoot.resolve("AGENTS.md")));
        assertFalse("agents/ never installed on Codex",
                Files.exists(codexRoot.resolve("agents/architect.md")));
        assertFalse("hooks/ never installed on Codex",
                Files.exists(codexRoot.resolve("hooks/hooks.json")));
        assertFalse("rules/ never installed on Codex",
                Files.exists(codexRoot.resolve("rules/git-workflow.md")));
        assertFalse("references not shipped to Codex",
                Files.exists(codexRoot.resolve("skills/java-patterns/references/spring.md")));
    }

    @Test
    public void codexOverrideWinsRegardlessOfZipOrder() throws IOException {
        AutoCliBundleExtractor extractor = new AutoCliBundleExtractor(
                claudeRoot, codexRoot, AutoCliInstallPolicy.BACKUP);
        extractor.extract(archive);

        // The codex.md version content is "CODEX OVERRIDE\n"; the regular .md is "REGULAR\n"
        // After extraction the Codex tree must hold the override content.
        String codexAutoContent = new String(
                Files.readAllBytes(codexRoot.resolve("prompts/auto.md")), StandardCharsets.UTF_8);
        assertEquals("CODEX OVERRIDE\n", codexAutoContent);

        // Claude tree must still hold the regular content (.codex.md is dropped on Claude side)
        String claudeAutoContent = new String(
                Files.readAllBytes(claudeRoot.resolve("commands/auto.md")), StandardCharsets.UTF_8);
        assertEquals("REGULAR\n", claudeAutoContent);

        // And there must be NO auto.codex.md file in either tree
        assertFalse(Files.exists(claudeRoot.resolve("commands/auto.codex.md")));
        assertFalse(Files.exists(codexRoot.resolve("prompts/auto.codex.md")));
    }

    @Test
    public void disabledCodexRootMeansOnlyClaudeIsWritten() throws IOException {
        AutoCliBundleExtractor claudeOnly = new AutoCliBundleExtractor(
                claudeRoot, AutoCliInstallPolicy.BACKUP);
        claudeOnly.extract(archive);

        assertTrue(Files.exists(claudeRoot.resolve("commands/auto.md")));
        // codexRoot folder still exists from setUp but must be empty
        assertFalse(Files.exists(codexRoot.resolve("prompts/auto.md")));
        assertFalse(Files.exists(codexRoot.resolve("AGENTS.md")));
    }

    @Test
    public void codexSideBackupTriggersWhenPromptExistedBefore() throws IOException {
        // Simulate a user with a custom Codex prompt file already in place,
        // then run the bundle install. BACKUP policy must rename the existing
        // file and write the bundled version on top — same contract as the
        // Claude side (which already has dedicated coverage).
        Path existingCodexPrompt = codexRoot.resolve("prompts/auto.md");
        Files.createDirectories(existingCodexPrompt.getParent());
        Files.write(existingCodexPrompt, "USER LOCAL CODEX".getBytes(StandardCharsets.UTF_8));

        new AutoCliBundleExtractor(claudeRoot, codexRoot, AutoCliInstallPolicy.BACKUP).extract(archive);

        // New (codex-override) content lives at the canonical path
        assertEquals("CODEX OVERRIDE\n",
                new String(Files.readAllBytes(existingCodexPrompt), StandardCharsets.UTF_8));

        // Backup sibling preserves the user's original content
        File promptsDir = codexRoot.resolve("prompts").toFile();
        File[] backups = promptsDir.listFiles((dir, name) -> name.startsWith("auto.md.backup."));
        assertTrue("Codex-side backup file must be created", backups != null && backups.length >= 1);
        assertEquals("USER LOCAL CODEX",
                new String(Files.readAllBytes(backups[0].toPath()), StandardCharsets.UTF_8));
    }

    private void writeSampleArchive(File out) throws IOException {
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(out))) {
            putEntry(zos, "agents/architect.md", "agent\n");
            putEntry(zos, "commands/auto.md", "REGULAR\n");
            putEntry(zos, "commands/auto.codex.md", "CODEX OVERRIDE\n");
            putEntry(zos, "commands/auto/route.md", "route subcommand\n");
            putEntry(zos, "commands/auto/create-hook.md", "not allowed on codex\n");
            putEntry(zos, "skills/git-workflow/SKILL.md", "git skill\n");
            putEntry(zos, "skills/java-patterns/SKILL.md", "java skill\n");
            putEntry(zos, "skills/java-patterns/references/spring.md", "spring ref\n");
            putEntry(zos, "skills/community/example/SKILL.md", "community example\n");
            putEntry(zos, "hooks/hooks.json", "{}\n");
            putEntry(zos, "rules/git-workflow.md", "rule\n");
            putEntry(zos, "AGENTS.md", "codex root doc\n");
        }
    }

    private void putEntry(ZipOutputStream zos, String name, String content) throws IOException {
        zos.putNextEntry(new ZipEntry(name));
        zos.write(content.getBytes(StandardCharsets.UTF_8));
        zos.closeEntry();
    }
}
