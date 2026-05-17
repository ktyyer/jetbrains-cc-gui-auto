package com.github.claudecodegui.bundle;

import com.intellij.openapi.diagnostic.Logger;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Extracts a vendored auto-cli archive into {@code ~/.claude/} (always) and
 * optionally {@code ~/.codex/} (when the user has Codex installed), so that
 * Claude Code or Codex CLI launched by this plugin can discover all bundled
 * commands, agents, skills, rules and hooks without any external installer.
 *
 * <p><b>Claude path remapping</b> (mirrors {@code auto-cli/scripts/install.js}
 * for the Claude side):
 * <pre>
 *   zip://agents/*.md                        -> ~/.claude/agents/*.md
 *   zip://commands/auto.md                   -> ~/.claude/commands/auto.md
 *   zip://commands/auto/*.md                 -> ~/.claude/commands/auto/*.md
 *   zip://commands/&lt;name&gt;.codex.md           -> (skipped, codex-only)
 *   zip://skills/&lt;name&gt;/SKILL.md             -> ~/.claude/skills/&lt;name&gt;.md   (flatten)
 *   zip://skills/&lt;name&gt;/references/&lt;f&gt;     -> ~/.claude/skills/&lt;name&gt;.references/&lt;f&gt;
 *   zip://skills/community/...               -> (skipped, examples-only)
 *   zip://hooks/**                           -> ~/.claude/hooks/**
 *   zip://rules/*.md                         -> ~/.claude/rules/*.md
 *   zip://AGENTS.md                          -> (skipped, codex root file)
 * </pre>
 *
 * <p><b>Codex path remapping</b> (only active when codexRoot is non-null and
 * the user-side {@code ~/.codex} directory exists):
 * <pre>
 *   zip://commands/auto.md                   -> ~/.codex/prompts/auto.md
 *   zip://commands/auto.codex.md             -> ~/.codex/prompts/auto.md   (overrides above)
 *   zip://commands/auto/&lt;f&gt;.md             -> ~/.codex/prompts/auto/&lt;f&gt;.md  (allow-list)
 *   zip://commands/auto/&lt;f&gt;.codex.md       -> ~/.codex/prompts/auto/&lt;f&gt;.md  (overrides above)
 *   zip://skills/&lt;name&gt;/SKILL.md             -> ~/.codex/skills/&lt;name&gt;/SKILL.md  (dir layout, no references)
 *   zip://AGENTS.md                          -> ~/.codex/AGENTS.md
 *   zip://agents/**, hooks/**, rules/**      -> (skipped, Codex unsupported)
 * </pre>
 *
 * <p><b>Conflict handling</b>: when a target file already exists, the policy
 * (BACKUP / SKIP / OVERWRITE) decides the outcome. BACKUP renames the existing
 * file to {@code <name>.backup.<yyyyMMdd-HHmmss-SSS>} before writing.
 *
 * <p>ZipSlip is guarded: every resolved path must remain underneath its
 * respective root.
 */
public final class AutoCliBundleExtractor {

    private static final Logger LOG = Logger.getInstance(AutoCliBundleExtractor.class);
    private static final DateTimeFormatter BACKUP_SUFFIX = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS");

    /** Top-level command files installable on the Codex side (allow-list). */
    private static final Set<String> CODEX_ALLOWED_TOP_LEVEL_COMMANDS = Collections.singleton("auto.md");

    /** Subdir → allowed filenames for Codex prompt subdirectories. */
    private static final Map<String, Set<String>> CODEX_ALLOWED_SUBDIR_COMMANDS = Collections.singletonMap(
            "auto",
            new HashSet<>(Arrays.asList("dashboard.md", "doctor.md", "learn.md", "route.md", "status.md"))
    );

    /** Skill names installable on the Codex side (allow-list, mirrors manifest.js CODEX_SKILL_DIRS). */
    private static final Set<String> CODEX_ALLOWED_SKILLS = new HashSet<>(Arrays.asList(
            "api-design", "brainstorming", "code-analyzer", "code-style-enforcer", "comment-standards",
            "dependency-analyzer", "error-patterns", "git-workflow", "init-project", "java-patterns",
            "logging-patterns", "performance-patterns", "prd-writer", "production-standards",
            "refactoring-patterns", "requirement-clarifier", "research-analyst", "robustness-patterns",
            "skill-creator", "skill-evaluator", "spec-driven", "systematic-debugging",
            "test-plan-writer", "using-git-worktrees", "workflow-patterns"
    ));

    private final Path claudeRoot;
    private final Path codexRoot;
    private final AutoCliInstallPolicy policy;

    public AutoCliBundleExtractor(Path claudeRoot, AutoCliInstallPolicy policy) {
        this(claudeRoot, null, policy);
    }

    /**
     * Dual-target extractor. When {@code codexRoot} is non-null, eligible
     * entries are also installed to the Codex tree using its own naming
     * conventions (prompts/, skills/&lt;name&gt;/SKILL.md, AGENTS.md).
     */
    public AutoCliBundleExtractor(Path claudeRoot, Path codexRoot, AutoCliInstallPolicy policy) {
        this.claudeRoot = claudeRoot.toAbsolutePath().normalize();
        this.codexRoot = codexRoot == null ? null : codexRoot.toAbsolutePath().normalize();
        this.policy = policy;
    }

    /**
     * Extract the archive. Returns a small result struct so callers can log a
     * one-line summary. When a Codex root is configured, files are written to
     * both trees in a single zip scan.
     */
    public ExtractionResult extract(File archive) throws IOException {
        if (archive == null) {
            throw new IOException("auto-cli archive is null");
        }
        if (!archive.exists()) {
            throw new IOException("auto-cli archive not found: " + archive);
        }
        Files.createDirectories(claudeRoot);
        if (codexRoot != null) {
            Files.createDirectories(codexRoot);
        }

        // Pre-scan to find which Codex prompt files have a *.codex.md override.
        // On Codex, the .codex.md version must win over the regular .md version
        // — without this, zip iteration order would decide which one persists.
        Set<String> codexOverrides = (codexRoot == null)
                ? Collections.emptySet()
                : scanCodexOverrides(archive);

        int claudeWritten = 0, claudeSkipped = 0, claudeBackedUp = 0;
        int codexWritten = 0, codexSkipped = 0, codexBackedUp = 0;

        try (ZipInputStream zis = new ZipInputStream(new BufferedInputStream(new FileInputStream(archive)))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                try {
                    if (entry.isDirectory()) {
                        // Directories are created on demand by the file-write path
                        continue;
                    }
                    byte[] payload = readEntryBytes(zis);

                    // --- Claude side -----------------------------------------------------------
                    Path claudeTarget = mapEntry(entry.getName());
                    if (claudeTarget != null) {
                        if (!claudeTarget.toAbsolutePath().normalize().startsWith(claudeRoot)) {
                            throw new IOException("Unsafe Claude entry path: " + entry.getName());
                        }
                        Result step = writeWithPolicy(claudeTarget, payload);
                        if (step == Result.WRITTEN) claudeWritten++;
                        else if (step == Result.BACKED_UP) { claudeWritten++; claudeBackedUp++; }
                        else claudeSkipped++;
                    }

                    // --- Codex side ------------------------------------------------------------
                    if (codexRoot != null) {
                        Path codexTarget = mapEntryForCodex(entry.getName(), codexOverrides);
                        if (codexTarget != null) {
                            if (!codexTarget.toAbsolutePath().normalize().startsWith(codexRoot)) {
                                throw new IOException("Unsafe Codex entry path: " + entry.getName());
                            }
                            Result step = writeWithPolicy(codexTarget, payload);
                            if (step == Result.WRITTEN) codexWritten++;
                            else if (step == Result.BACKED_UP) { codexWritten++; codexBackedUp++; }
                            else codexSkipped++;
                        }
                    }
                } finally {
                    zis.closeEntry();
                }
            }
        }

        LOG.info(String.format(
                "[AutoCliBundle] Claude: written=%d, skipped=%d, backedUp=%d, target=%s",
                claudeWritten, claudeSkipped, claudeBackedUp, claudeRoot));
        if (codexRoot != null) {
            LOG.info(String.format(
                    "[AutoCliBundle] Codex:  written=%d, skipped=%d, backedUp=%d, target=%s",
                    codexWritten, codexSkipped, codexBackedUp, codexRoot));
        }
        return new ExtractionResult(
                claudeWritten + codexWritten,
                claudeSkipped + codexSkipped,
                claudeBackedUp + codexBackedUp);
    }

    /**
     * Map an archive entry path to its destination under {@code claudeRoot},
     * or return {@code null} when the entry should be skipped (codex-only,
     * community examples, AGENTS.md, etc.).
     *
     * <p>Package-private to allow targeted unit testing.
     */
    Path mapEntry(String entryName) {
        String normalized = entryName.replace('\\', '/');
        if (normalized.isEmpty() || normalized.endsWith("/.gitkeep")) {
            return null;
        }
        // Top-level skip list (Codex-only or non-installable content)
        if (normalized.equals("AGENTS.md")
                || normalized.equals("source-package.json")
                || normalized.equals("AUTO-CLI-LICENSE")
                || normalized.startsWith("skills/community/")) {
            return null;
        }
        // Codex-only commands
        if (normalized.endsWith(".codex.md")) {
            return null;
        }

        // agents/, commands/, hooks/, rules/ keep their path verbatim under ~/.claude/
        if (normalized.startsWith("agents/")
                || normalized.startsWith("commands/")
                || normalized.startsWith("hooks/")
                || normalized.startsWith("rules/")) {
            return claudeRoot.resolve(normalized);
        }

        // skills/<name>/SKILL.md -> skills/<name>.md (flatten)
        // skills/<name>/references/<file> -> skills/<name>.references/<file>
        if (normalized.startsWith("skills/")) {
            String rest = normalized.substring("skills/".length());
            int firstSlash = rest.indexOf('/');
            if (firstSlash < 0) {
                // skills/<file> at top level — unknown, skip to avoid polluting ~/.claude/skills/
                return null;
            }
            String skillName = rest.substring(0, firstSlash);
            String inner = rest.substring(firstSlash + 1);
            if (inner.equals("SKILL.md")) {
                return claudeRoot.resolve("skills").resolve(skillName + ".md");
            }
            if (inner.startsWith("references/")) {
                String refTail = inner.substring("references/".length());
                return claudeRoot.resolve("skills")
                        .resolve(skillName + ".references")
                        .resolve(refTail);
            }
            // Any other file in a skill dir is treated as auxiliary — keep co-located
            return claudeRoot.resolve("skills")
                    .resolve(skillName + ".references")
                    .resolve(inner);
        }

        // Unknown top-level entry — skip to stay conservative
        return null;
    }

    /**
     * Map an archive entry to its destination under {@code codexRoot}, or
     * {@code null} when the entry is not installable on the Codex side. The
     * {@code codexOverrides} set contains every Claude-side filename that has
     * a {@code .codex.md} override in the archive — non-override entries are
     * suppressed when an override exists so the {@code .codex.md} version wins.
     *
     * <p>Package-private to allow targeted unit testing.
     */
    Path mapEntryForCodex(String entryName, Set<String> codexOverrides) {
        if (codexRoot == null) {
            return null;
        }
        String normalized = entryName.replace('\\', '/');
        if (normalized.isEmpty() || normalized.endsWith("/.gitkeep")) {
            return null;
        }

        // Skip Claude-only or non-installable content
        if (normalized.equals("source-package.json")
                || normalized.equals("AUTO-CLI-LICENSE")
                || normalized.startsWith("agents/")
                || normalized.startsWith("hooks/")
                || normalized.startsWith("rules/")
                || normalized.startsWith("skills/community/")) {
            return null;
        }

        // The .codex.md override convention is currently only defined for
        // commands/. Any other tree (e.g. a hypothetical AGENTS.codex.md or
        // skills/x/SKILL.codex.md introduced upstream) is treated as an
        // installable-content surprise — we refuse to silently drop or guess
        // its target. Callers should update mapping + overrides if the
        // contract evolves.
        if (normalized.endsWith(".codex.md") && !normalized.startsWith("commands/")) {
            LOG.warn("[AutoCliBundle] Unexpected .codex.md outside commands/: " + normalized
                    + " — skipped. Update mapEntryForCodex if upstream introduced this convention.");
            return null;
        }

        // Codex root file: AGENTS.md sits at the Codex home root
        if (normalized.equals("AGENTS.md")) {
            return codexRoot.resolve("AGENTS.md");
        }

        // Commands → ~/.codex/prompts/
        if (normalized.startsWith("commands/")) {
            String rest = normalized.substring("commands/".length());
            int slash = rest.indexOf('/');
            if (slash < 0) {
                // commands/<file>.md (top-level)
                String regularName = stripCodexSuffix(rest);
                if (!CODEX_ALLOWED_TOP_LEVEL_COMMANDS.contains(regularName)) {
                    return null;
                }
                // Suppress regular .md when a .codex.md override exists for it
                if (!rest.endsWith(".codex.md") && codexOverrides.contains(normalized)) {
                    return null;
                }
                return codexRoot.resolve("prompts").resolve(regularName);
            }
            // commands/<subdir>/<file>.md
            String subdir = rest.substring(0, slash);
            String tail = rest.substring(slash + 1);
            Set<String> allowed = CODEX_ALLOWED_SUBDIR_COMMANDS.get(subdir);
            if (allowed == null) {
                return null;
            }
            String regularName = stripCodexSuffix(tail);
            if (!allowed.contains(regularName)) {
                return null;
            }
            if (!tail.endsWith(".codex.md") && codexOverrides.contains(normalized)) {
                return null;
            }
            return codexRoot.resolve("prompts").resolve(subdir).resolve(regularName);
        }

        // Skills → ~/.codex/skills/<name>/SKILL.md (preserve dir layout)
        // References intentionally not shipped — Codex consumes only the SKILL file.
        if (normalized.startsWith("skills/")) {
            String rest = normalized.substring("skills/".length());
            int slash = rest.indexOf('/');
            if (slash < 0) {
                return null;
            }
            String skillName = rest.substring(0, slash);
            String inner = rest.substring(slash + 1);
            if (!CODEX_ALLOWED_SKILLS.contains(skillName)) {
                return null;
            }
            if (inner.equals("SKILL.md")) {
                return codexRoot.resolve("skills").resolve(skillName).resolve("SKILL.md");
            }
            return null;
        }

        return null;
    }

    private static String stripCodexSuffix(String name) {
        if (name.endsWith(".codex.md")) {
            return name.substring(0, name.length() - ".codex.md".length()) + ".md";
        }
        return name;
    }

    private Set<String> scanCodexOverrides(File archive) throws IOException {
        Set<String> overrides = new HashSet<>();
        try (ZipInputStream zis = new ZipInputStream(new BufferedInputStream(new FileInputStream(archive)))) {
            ZipEntry e;
            while ((e = zis.getNextEntry()) != null) {
                String n = e.getName().replace('\\', '/');
                if (n.startsWith("commands/") && n.endsWith(".codex.md")) {
                    String regular = n.substring(0, n.length() - ".codex.md".length()) + ".md";
                    overrides.add(regular);
                }
                zis.closeEntry();
            }
        }
        return overrides;
    }

    private byte[] readEntryBytes(ZipInputStream zis) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = zis.read(buf)) > 0) {
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    private Result writeWithPolicy(Path target, byte[] payload) throws IOException {
        Files.createDirectories(target.getParent());

        boolean existed = Files.exists(target);
        if (existed) {
            if (policy == AutoCliInstallPolicy.SKIP) {
                return Result.SKIPPED;
            }
            if (policy == AutoCliInstallPolicy.BACKUP) {
                Path backup = target.resolveSibling(
                        target.getFileName().toString() + ".backup." + LocalDateTime.now().format(BACKUP_SUFFIX));
                Files.move(target, backup, StandardCopyOption.REPLACE_EXISTING);
            }
            // OVERWRITE: fall through, copy below replaces
        }

        try (ByteArrayInputStream in = new ByteArrayInputStream(payload)) {
            Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
        }
        return existed && policy == AutoCliInstallPolicy.BACKUP ? Result.BACKED_UP : Result.WRITTEN;
    }

    enum Result { WRITTEN, BACKED_UP, SKIPPED }

    public static final class ExtractionResult {
        public final int filesWritten;
        public final int filesSkipped;
        public final int filesBackedUp;

        ExtractionResult(int filesWritten, int filesSkipped, int filesBackedUp) {
            this.filesWritten = filesWritten;
            this.filesSkipped = filesSkipped;
            this.filesBackedUp = filesBackedUp;
        }
    }
}
