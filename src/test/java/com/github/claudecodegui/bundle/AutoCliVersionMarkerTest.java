package com.github.claudecodegui.bundle;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Path;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Idempotency contract for the on-disk version marker — drives the
 * "install only when needed" decision in {@link AutoCliBundleService}.
 */
public class AutoCliVersionMarkerTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void missingMarkerReadsAsNull() throws IOException {
        AutoCliVersionMarker marker = new AutoCliVersionMarker(tmp.newFolder().toPath().resolve(".auto-cli-bundle-version"));
        assertNull(marker.readInstalledVersion());
    }

    @Test
    public void writeThenReadRoundTrip() throws IOException {
        Path path = tmp.newFolder().toPath().resolve(".auto-cli-bundle-version");
        AutoCliVersionMarker marker = new AutoCliVersionMarker(path);
        marker.writeInstalledVersion("0.41.0");
        assertEquals("0.41.0", marker.readInstalledVersion());
    }

    @Test
    public void writeCreatesParentDirectories() throws IOException {
        Path path = tmp.newFolder().toPath().resolve("nested/deep/.auto-cli-bundle-version");
        AutoCliVersionMarker marker = new AutoCliVersionMarker(path);
        marker.writeInstalledVersion("0.41.0");
        assertEquals("0.41.0", marker.readInstalledVersion());
    }

    @Test
    public void needsInstallWhenMarkerAbsent() throws IOException {
        AutoCliVersionMarker marker = new AutoCliVersionMarker(tmp.newFolder().toPath().resolve("missing"));
        assertTrue(marker.needsInstall("0.41.0"));
    }

    @Test
    public void needsInstallWhenVersionDiffers() throws IOException {
        Path path = tmp.newFolder().toPath().resolve(".auto-cli-bundle-version");
        AutoCliVersionMarker marker = new AutoCliVersionMarker(path);
        marker.writeInstalledVersion("0.40.0");
        assertTrue(marker.needsInstall("0.41.0"));
    }

    @Test
    public void noInstallNeededWhenVersionMatches() throws IOException {
        Path path = tmp.newFolder().toPath().resolve(".auto-cli-bundle-version");
        AutoCliVersionMarker marker = new AutoCliVersionMarker(path);
        marker.writeInstalledVersion("0.41.0");
        assertFalse(marker.needsInstall("0.41.0"));
    }

    @Test
    public void emptyMarkerCountsAsMissing() throws IOException {
        Path path = tmp.newFolder().toPath().resolve(".auto-cli-bundle-version");
        AutoCliVersionMarker marker = new AutoCliVersionMarker(path);
        marker.writeInstalledVersion(""); // intentional empty
        assertNull(marker.readInstalledVersion());
        assertTrue(marker.needsInstall("0.41.0"));
    }
}
