package com.github.claudecodegui.bundle;

import org.junit.Test;

import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Covers the entry → destination path mapping inside the extractor. This is
 * the install-time contract: source layout (zip) → user-facing layout
 * (~/.claude/). Mirrors auto-cli/scripts/install.js for the Claude side.
 */
public class AutoCliBundleExtractorMappingTest {

    private final Path root = Paths.get("/home/u/.claude").toAbsolutePath();
    private final AutoCliBundleExtractor extractor =
            new AutoCliBundleExtractor(root, AutoCliInstallPolicy.BACKUP);

    @Test
    public void agentsKeepRelativeLayout() {
        Path mapped = extractor.mapEntry("agents/architect.md");
        assertEquals(root.resolve("agents/architect.md"), mapped);
    }

    @Test
    public void commandsTopLevelKeepName() {
        Path mapped = extractor.mapEntry("commands/auto.md");
        assertEquals(root.resolve("commands/auto.md"), mapped);
    }

    @Test
    public void commandsAutoSubdirPreserved() {
        Path mapped = extractor.mapEntry("commands/auto/route.md");
        assertEquals(root.resolve("commands/auto/route.md"), mapped);
    }

    @Test
    public void codexOverrideCommandsAreSkipped() {
        assertNull(extractor.mapEntry("commands/auto.codex.md"));
    }

    @Test
    public void skillFlattensIntoTopLevelMd() {
        Path mapped = extractor.mapEntry("skills/git-workflow/SKILL.md");
        assertEquals(root.resolve("skills/git-workflow.md"), mapped);
    }

    @Test
    public void skillReferencesRouteToDottedReferencesDir() {
        Path mapped = extractor.mapEntry("skills/java-patterns/references/spring-boot.md");
        assertEquals(root.resolve("skills/java-patterns.references/spring-boot.md"), mapped);
    }

    @Test
    public void skillsCommunityIsSkipped() {
        assertNull(extractor.mapEntry("skills/community/example/SKILL.md"));
    }

    @Test
    public void hooksPreserveDeepPaths() {
        Path mapped = extractor.mapEntry("hooks/lib/util.js");
        assertEquals(root.resolve("hooks/lib/util.js"), mapped);
    }

    @Test
    public void rulesKeepRelativeLayout() {
        Path mapped = extractor.mapEntry("rules/git-workflow.md");
        assertEquals(root.resolve("rules/git-workflow.md"), mapped);
    }

    @Test
    public void rootMetadataFilesSkipped() {
        assertNull(extractor.mapEntry("AGENTS.md"));
        assertNull(extractor.mapEntry("source-package.json"));
        assertNull(extractor.mapEntry("AUTO-CLI-LICENSE"));
    }

    @Test
    public void emptyEntryIsSkipped() {
        assertNull(extractor.mapEntry(""));
    }

    @Test
    public void unknownTopLevelIsSkipped() {
        // Defensive: keep anything we don't recognize out of ~/.claude/
        assertNull(extractor.mapEntry("totally-unexpected/file.md"));
    }

    @Test
    public void skillsTopLevelSingleFileIsSkipped() {
        // Future upstream readme files like skills/README.md must not pollute ~/.claude/skills/
        assertNull(extractor.mapEntry("skills/README.md"));
    }

    @Test
    public void allMappedPathsStayUnderRoot() {
        // Sanity check against ZipSlip-style attempts on the mapping layer.
        // (The extractor also rejects unsafe paths at write time.)
        Path mapped = extractor.mapEntry("agents/architect.md");
        assertTrue("mapped path must stay under root", mapped.startsWith(root));
    }
}
