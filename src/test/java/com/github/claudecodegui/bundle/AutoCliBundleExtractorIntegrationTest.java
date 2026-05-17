package com.github.claudecodegui.bundle;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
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
 * End-to-end extraction test using a synthetic zip on a temp folder.
 * Verifies (1) fresh extraction writes expected files,
 *          (2) re-running with BACKUP renames the existing file to *.backup.*,
 *          (3) SKIP policy leaves an existing file untouched,
 *          (4) ZipSlip-style ../ entries are rejected.
 */
public class AutoCliBundleExtractorIntegrationTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private File archive;
    private Path target;

    @Before
    public void setUp() throws IOException {
        archive = tmp.newFile("auto-cli.zip");
        target = tmp.newFolder("claude-root").toPath();
        writeSampleArchive(archive);
    }

    @Test
    public void freshInstallWritesAllExpectedFiles() throws IOException {
        AutoCliBundleExtractor extractor = new AutoCliBundleExtractor(target, AutoCliInstallPolicy.BACKUP);
        AutoCliBundleExtractor.ExtractionResult result = extractor.extract(archive);

        assertTrue(Files.exists(target.resolve("agents/architect.md")));
        assertTrue(Files.exists(target.resolve("commands/auto.md")));
        assertTrue(Files.exists(target.resolve("skills/git-workflow.md")));
        assertFalse("codex-only entries must be skipped",
                Files.exists(target.resolve("commands/auto.codex.md")));
        assertFalse("AGENTS.md is a codex root file, not installed",
                Files.exists(target.resolve("AGENTS.md")));
        assertEquals(0, result.filesBackedUp);
        assertTrue("at least the four installable files must be written",
                result.filesWritten >= 4);
    }

    @Test
    public void rerunWithBackupRenamesExisting() throws IOException {
        AutoCliBundleExtractor extractor = new AutoCliBundleExtractor(target, AutoCliInstallPolicy.BACKUP);
        extractor.extract(archive);

        // Mutate the user-installed file to simulate local customization
        Files.write(target.resolve("commands/auto.md"), "USER EDIT".getBytes(StandardCharsets.UTF_8));

        AutoCliBundleExtractor.ExtractionResult second = extractor.extract(archive);
        assertTrue("expected at least one backup", second.filesBackedUp >= 1);

        // Find the backup sibling and confirm it still carries the user edit
        File commandsDir = target.resolve("commands").toFile();
        File[] backups = commandsDir.listFiles((dir, name) -> name.startsWith("auto.md.backup."));
        assertTrue("backup file must be created", backups != null && backups.length >= 1);
        String backupContent = new String(Files.readAllBytes(backups[0].toPath()), StandardCharsets.UTF_8);
        assertEquals("USER EDIT", backupContent);
    }

    @Test
    public void skipPolicyLeavesExistingUntouched() throws IOException {
        new AutoCliBundleExtractor(target, AutoCliInstallPolicy.BACKUP).extract(archive);

        Files.write(target.resolve("commands/auto.md"), "USER EDIT".getBytes(StandardCharsets.UTF_8));

        AutoCliBundleExtractor skip = new AutoCliBundleExtractor(target, AutoCliInstallPolicy.SKIP);
        skip.extract(archive);

        String content = new String(Files.readAllBytes(target.resolve("commands/auto.md")), StandardCharsets.UTF_8);
        assertEquals("SKIP must not overwrite user content", "USER EDIT", content);
    }

    @Test(expected = IOException.class)
    public void zipSlipEntryIsRejected() throws IOException {
        File evil = tmp.newFile("evil.zip");
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(evil))) {
            ZipEntry e = new ZipEntry("../../escaped.md");
            zos.putNextEntry(e);
            zos.write("bad".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
            // Add a "rules/" entry so the mapper recognizes the prefix and emits a path that triggers the safety check
            ZipEntry r = new ZipEntry("rules/../../escaped2.md");
            zos.putNextEntry(r);
            zos.write("bad2".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
        new AutoCliBundleExtractor(target, AutoCliInstallPolicy.OVERWRITE).extract(evil);
    }

    private void writeSampleArchive(File out) throws IOException {
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(out))) {
            putEntry(zos, "agents/architect.md", "# architect agent\n");
            putEntry(zos, "commands/auto.md", "# /auto command\n");
            putEntry(zos, "commands/auto.codex.md", "# codex override\n");
            putEntry(zos, "commands/auto/route.md", "# route subcommand\n");
            putEntry(zos, "skills/git-workflow/SKILL.md", "# git skill\n");
            putEntry(zos, "skills/java-patterns/SKILL.md", "# java skill\n");
            putEntry(zos, "skills/java-patterns/references/spring.md", "spring ref\n");
            putEntry(zos, "skills/community/example/SKILL.md", "community example\n");
            putEntry(zos, "hooks/hooks.json", "{}\n");
            putEntry(zos, "rules/git-workflow.md", "# git rule\n");
            putEntry(zos, "AGENTS.md", "# root codex doc\n");
            putEntry(zos, "source-package.json", "{\"version\":\"x\"}\n");
        }
    }

    private void putEntry(ZipOutputStream zos, String name, String content) throws IOException {
        zos.putNextEntry(new ZipEntry(name));
        zos.write(content.getBytes(StandardCharsets.UTF_8));
        zos.closeEntry();
    }
}
