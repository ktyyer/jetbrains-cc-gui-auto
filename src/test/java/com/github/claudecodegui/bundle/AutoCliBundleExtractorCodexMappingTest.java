package com.github.claudecodegui.bundle;

import org.junit.Test;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/**
 * Codex-side mapping contract — mirrors {@code auto-cli/scripts/install.js}
 * detectTools()+copyCommands()+copySkills() semantics for the Codex tree.
 * Together with {@link AutoCliBundleExtractorMappingTest}, this nails down
 * the full dual-target install behavior.
 */
public class AutoCliBundleExtractorCodexMappingTest {

    private final Path claudeRoot = Paths.get("/home/u/.claude").toAbsolutePath();
    private final Path codexRoot = Paths.get("/home/u/.codex").toAbsolutePath();
    private final AutoCliBundleExtractor extractor =
            new AutoCliBundleExtractor(claudeRoot, codexRoot, AutoCliInstallPolicy.BACKUP);
    private final Set<String> noOverrides = Collections.emptySet();
    private final Set<String> autoOverrides = new HashSet<>(Collections.singletonList("commands/auto.md"));

    // --- Commands -------------------------------------------------------------

    @Test
    public void topLevelAutoMdGoesToPromptsAutoMd() {
        assertEquals(codexRoot.resolve("prompts/auto.md"),
                extractor.mapEntryForCodex("commands/auto.md", noOverrides));
    }

    @Test
    public void topLevelAutoIsSuppressedWhenCodexOverrideExists() {
        assertNull("regular auto.md must defer to auto.codex.md when both present",
                extractor.mapEntryForCodex("commands/auto.md", autoOverrides));
    }

    @Test
    public void codexOverrideCommandLandsAtBareName() {
        assertEquals(codexRoot.resolve("prompts/auto.md"),
                extractor.mapEntryForCodex("commands/auto.codex.md", autoOverrides));
    }

    @Test
    public void disallowedTopLevelCommandIsSkipped() {
        // Only auto.md is on the Codex allow-list at the top level
        assertNull(extractor.mapEntryForCodex("commands/other.md", noOverrides));
    }

    @Test
    public void allowedSubdirCommandLandsUnderPromptsAuto() {
        assertEquals(codexRoot.resolve("prompts/auto/route.md"),
                extractor.mapEntryForCodex("commands/auto/route.md", noOverrides));
    }

    @Test
    public void disallowedSubdirCommandIsSkipped() {
        // create-hook.md is not in the Codex allow-list for subdir 'auto'
        assertNull(extractor.mapEntryForCodex("commands/auto/create-hook.md", noOverrides));
    }

    @Test
    public void subdirCodexOverrideLandsAtBareName() {
        Set<String> overrides = new HashSet<>();
        overrides.add("commands/auto/route.md");
        assertEquals(codexRoot.resolve("prompts/auto/route.md"),
                extractor.mapEntryForCodex("commands/auto/route.codex.md", overrides));
    }

    @Test
    public void subdirRegularIsSuppressedWhenOverrideExists() {
        Set<String> overrides = new HashSet<>();
        overrides.add("commands/auto/route.md");
        assertNull(extractor.mapEntryForCodex("commands/auto/route.md", overrides));
    }

    @Test
    public void unknownSubdirIsSkipped() {
        assertNull(extractor.mapEntryForCodex("commands/other-subdir/x.md", noOverrides));
    }

    // --- Skills ---------------------------------------------------------------

    @Test
    public void allowedSkillKeepsDirectoryLayout() {
        assertEquals(codexRoot.resolve("skills/git-workflow/SKILL.md"),
                extractor.mapEntryForCodex("skills/git-workflow/SKILL.md", noOverrides));
    }

    @Test
    public void disallowedSkillIsSkipped() {
        // 'community' is filtered before the allow-list check, but a hypothetical
        // unknown skill must also be rejected
        assertNull(extractor.mapEntryForCodex("skills/not-on-the-list/SKILL.md", noOverrides));
    }

    @Test
    public void skillReferencesAreNotShippedToCodex() {
        assertNull(extractor.mapEntryForCodex("skills/java-patterns/references/spring.md", noOverrides));
    }

    @Test
    public void communitySkillsAlwaysSkipped() {
        assertNull(extractor.mapEntryForCodex("skills/community/example/SKILL.md", noOverrides));
    }

    // --- Root files & disallowed prefixes -------------------------------------

    @Test
    public void agentsMdLandsAtCodexRoot() {
        assertEquals(codexRoot.resolve("AGENTS.md"),
                extractor.mapEntryForCodex("AGENTS.md", noOverrides));
    }

    @Test
    public void agentsDirectoryIsSkippedOnCodex() {
        assertNull(extractor.mapEntryForCodex("agents/architect.md", noOverrides));
    }

    @Test
    public void hooksAreSkippedOnCodex() {
        assertNull(extractor.mapEntryForCodex("hooks/hooks.json", noOverrides));
    }

    @Test
    public void rulesAreSkippedOnCodex() {
        assertNull(extractor.mapEntryForCodex("rules/git-workflow.md", noOverrides));
    }

    @Test
    public void metadataFilesAreSkipped() {
        assertNull(extractor.mapEntryForCodex("source-package.json", noOverrides));
        assertNull(extractor.mapEntryForCodex("AUTO-CLI-LICENSE", noOverrides));
    }

    // --- Disabled when codexRoot is null --------------------------------------

    @Test
    public void claudeOnlyExtractorReturnsNullForCodex() {
        AutoCliBundleExtractor claudeOnly = new AutoCliBundleExtractor(claudeRoot, AutoCliInstallPolicy.BACKUP);
        assertNull(claudeOnly.mapEntryForCodex("commands/auto.md", noOverrides));
        assertNull(claudeOnly.mapEntryForCodex("AGENTS.md", noOverrides));
    }

    // --- Defensive: .codex.md outside commands/ is rejected, not silently dropped --

    @Test
    public void agentsCodexMdIsRejectedNotSilentlyMisrouted() {
        // If upstream ever ships AGENTS.codex.md, the override convention is
        // not yet defined here — we explicitly skip with a warning rather than
        // route it to AGENTS.md silently.
        assertNull(extractor.mapEntryForCodex("AGENTS.codex.md", noOverrides));
    }

    @Test
    public void skillCodexMdIsRejectedNotSilentlyMisrouted() {
        // Same defensive policy for skills/<name>/SKILL.codex.md
        assertNull(extractor.mapEntryForCodex("skills/git-workflow/SKILL.codex.md", noOverrides));
    }
}
