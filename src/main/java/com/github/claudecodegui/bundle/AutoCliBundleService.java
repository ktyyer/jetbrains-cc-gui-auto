package com.github.claudecodegui.bundle;

import com.github.claudecodegui.util.PlatformUtils;
import com.intellij.openapi.diagnostic.Logger;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * High-level entry point for the offline auto-cli installer.
 *
 * <p>Typical usage from a {@code ProjectActivity} on the EDT-friendly side:
 * <pre>
 *   new AutoCliBundleService().installIfNeeded();
 * </pre>
 *
 * <p>The service is idempotent: it consults
 * {@link AutoCliVersionMarker} and only re-extracts when the bundled version
 * differs from the marker (or the marker is missing). When extraction runs it
 * always uses {@link AutoCliInstallPolicy#BACKUP} for user-side safety.
 *
 * <p>All failure modes are logged but never rethrown — the plugin must
 * continue to work even when the bundle cannot be installed (e.g. read-only
 * home dir or missing archive in a dev sandbox).
 */
public final class AutoCliBundleService {

    private static final Logger LOG = Logger.getInstance(AutoCliBundleService.class);

    private final AutoCliVersionMarker marker;
    private final AutoCliInstallPolicy conflictPolicy;

    public AutoCliBundleService() {
        this(new AutoCliVersionMarker(), AutoCliInstallPolicy.BACKUP);
    }

    AutoCliBundleService(AutoCliVersionMarker marker, AutoCliInstallPolicy conflictPolicy) {
        this.marker = marker;
        this.conflictPolicy = conflictPolicy;
    }

    /**
     * Run the install if and only if the bundled version differs from the
     * currently installed one. Returns the outcome so callers (StartupActivity,
     * settings UI) can surface a single-line notification.
     */
    public InstallOutcome installIfNeeded() {
        File archive = AutoCliBundleLocator.locateArchive();
        if (archive == null) {
            LOG.info("[AutoCliBundle] No bundled archive available, skipping install");
            return InstallOutcome.skipped("no archive bundled");
        }

        String bundledVersion = readBundledVersion();
        if (bundledVersion == null) {
            LOG.warn("[AutoCliBundle] Bundled version file missing — using archive checksum surrogate");
            bundledVersion = "unknown-" + archive.length();
        }

        if (!marker.needsInstall(bundledVersion)) {
            LOG.debug("[AutoCliBundle] Already at version " + bundledVersion + " — no install needed");
            return InstallOutcome.upToDate(bundledVersion);
        }

        Path claudeRoot = Paths.get(PlatformUtils.getHomeDirectory(), ".claude");
        Path codexRoot = resolveCodexRootIfPresent();
        AutoCliBundleExtractor extractor = new AutoCliBundleExtractor(claudeRoot, codexRoot, conflictPolicy);
        AutoCliBundleExtractor.ExtractionResult result;
        try {
            result = extractor.extract(archive);
        } catch (IOException e) {
            LOG.warn("[AutoCliBundle] Install failed: " + e.getMessage(), e);
            return InstallOutcome.failed(e.getMessage());
        }

        // Extraction succeeded — files are already on disk. Marker write
        // failures must not regress the result to FAILED, otherwise the next
        // launch would re-extract and back-up everything that landed here.
        try {
            marker.writeInstalledVersion(bundledVersion);
        } catch (IOException e) {
            LOG.warn("[AutoCliBundle] Files written but version marker could not be persisted: "
                    + e.getMessage() + " — next launch may redundantly re-extract.", e);
        }
        LOG.info("[AutoCliBundle] Installed " + bundledVersion
                + " (written=" + result.filesWritten
                + ", backedUp=" + result.filesBackedUp
                + ", codex=" + (codexRoot != null) + ")");
        return InstallOutcome.installed(bundledVersion, result);
    }

    /**
     * Return {@code ~/.codex} only when the user has already created it
     * (i.e. they actually use the Codex CLI). Mirrors {@code install.js}
     * {@code detectTools()} — never creates the directory just to install
     * into an empty tree.
     *
     * <p>An escape hatch is provided via the system property
     * {@code claudecodegui.codex.install.disabled=true}: when set, Codex
     * installation is suppressed even if the directory exists. Useful for
     * users who keep {@code ~/.codex} around but do not want plugin-managed
     * prompt files to live alongside their custom content.
     */
    private Path resolveCodexRootIfPresent() {
        if (Boolean.getBoolean("claudecodegui.codex.install.disabled")) {
            LOG.info("[AutoCliBundle] Codex install disabled via system property");
            return null;
        }
        Path codexHome = Paths.get(PlatformUtils.getHomeDirectory(), ".codex");
        return java.nio.file.Files.isDirectory(codexHome) ? codexHome : null;
    }

    private String readBundledVersion() {
        File versionFile = AutoCliBundleLocator.locateVersionFile();
        if (versionFile == null) {
            return null;
        }
        try {
            String content = new String(Files.readAllBytes(versionFile.toPath()), StandardCharsets.UTF_8).trim();
            return content.isEmpty() ? null : content;
        } catch (IOException e) {
            LOG.warn("[AutoCliBundle] Failed to read bundled version file: " + e.getMessage());
            return null;
        }
    }

    /** Result envelope used by the StartupActivity / settings UI to render outcome. */
    public static final class InstallOutcome {
        public enum State { INSTALLED, UP_TO_DATE, SKIPPED, FAILED }

        public final State state;
        public final String version;
        public final String message;
        public final AutoCliBundleExtractor.ExtractionResult extraction;

        private InstallOutcome(State state, String version, String message,
                               AutoCliBundleExtractor.ExtractionResult extraction) {
            this.state = state;
            this.version = version;
            this.message = message;
            this.extraction = extraction;
        }

        static InstallOutcome installed(String version, AutoCliBundleExtractor.ExtractionResult e) {
            return new InstallOutcome(State.INSTALLED, version, "installed", e);
        }

        static InstallOutcome upToDate(String version) {
            return new InstallOutcome(State.UP_TO_DATE, version, "up-to-date", null);
        }

        static InstallOutcome skipped(String reason) {
            return new InstallOutcome(State.SKIPPED, null, reason, null);
        }

        static InstallOutcome failed(String message) {
            return new InstallOutcome(State.FAILED, null, message, null);
        }
    }
}
