package com.github.claudecodegui.bundle;

import com.github.claudecodegui.util.PlatformUtils;
import com.intellij.openapi.diagnostic.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Reads and writes the {@code ~/.claude/.auto-cli-bundle-version} marker file
 * used for idempotent deployment of the bundled auto-cli resources.
 *
 * <p>The marker holds the bundled version string (e.g. {@code 0.41.0}). It is
 * consulted on every plugin startup: when the marker is absent or holds an
 * older version than what the plugin ships, the bundle is re-extracted.
 *
 * <p>Reads never throw — a missing or malformed marker is reported as
 * {@code null} and treated as "needs install" by the caller.
 */
public final class AutoCliVersionMarker {

    private static final Logger LOG = Logger.getInstance(AutoCliVersionMarker.class);

    private static final String MARKER_FILENAME = ".auto-cli-bundle-version";

    private final Path markerPath;

    public AutoCliVersionMarker() {
        this(defaultMarkerPath());
    }

    AutoCliVersionMarker(Path markerPath) {
        this.markerPath = markerPath;
    }

    private static Path defaultMarkerPath() {
        String home = PlatformUtils.getHomeDirectory();
        return Paths.get(home, ".claude", MARKER_FILENAME);
    }

    /**
     * @return the installed bundle version, or {@code null} when the marker is
     *     absent, empty or unreadable. Never throws.
     */
    public String readInstalledVersion() {
        if (!Files.exists(markerPath)) {
            return null;
        }
        try {
            String content = new String(Files.readAllBytes(markerPath), StandardCharsets.UTF_8).trim();
            return content.isEmpty() ? null : content;
        } catch (IOException e) {
            LOG.warn("[AutoCliBundle] Failed to read version marker: " + e.getMessage());
            return null;
        }
    }

    /**
     * Atomically write the version string. Creates parent directories as
     * needed. Throws {@link IOException} so callers can decide whether to
     * surface or swallow.
     */
    public void writeInstalledVersion(String version) throws IOException {
        Files.createDirectories(markerPath.getParent());
        Files.write(markerPath, version.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Decide whether a re-extraction is required, given the version shipped
     * with the current plugin. Returns {@code true} when:
     * <ul>
     *   <li>no marker exists yet (fresh install), or</li>
     *   <li>marker contents differ from the bundled version (upgrade or
     *       downgrade — the latter typically only in dev).</li>
     * </ul>
     */
    public boolean needsInstall(String bundledVersion) {
        if (bundledVersion == null || bundledVersion.isEmpty()) {
            return false;
        }
        String installed = readInstalledVersion();
        return !bundledVersion.equals(installed);
    }

    Path getMarkerPath() {
        return markerPath;
    }
}
