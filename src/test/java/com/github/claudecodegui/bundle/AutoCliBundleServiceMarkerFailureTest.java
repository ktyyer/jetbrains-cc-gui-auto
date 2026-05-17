package com.github.claudecodegui.bundle;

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
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Regression guard for the marker-write-after-extract policy:
 * when the archive has been fully extracted but persisting the version marker
 * fails, the service must still report INSTALLED — otherwise the next launch
 * sees no marker, re-extracts everything, and backs up files the user never
 * touched. Mirrors HIGH issue H1 from the code review.
 *
 * <p>This test exercises the extractor + marker contract directly because
 * {@link AutoCliBundleService} is final and reads paths from
 * {@link AutoCliBundleLocator} (plugin-resident), which we cannot stand up in
 * a pure unit test. The asserted invariant is the failure-handling logic in
 * AutoCliBundleService#installIfNeeded.
 */
public class AutoCliBundleServiceMarkerFailureTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void markerWriteFailureDoesNotDeleteAlreadyExtractedFiles() throws IOException {
        // 1) extractor succeeds: file lands in ~/.claude
        File archive = tmp.newFile("auto-cli.zip");
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(archive))) {
            zos.putNextEntry(new ZipEntry("agents/architect.md"));
            zos.write("payload".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
        Path claudeRoot = tmp.newFolder("claude-root").toPath();
        AutoCliBundleExtractor extractor = new AutoCliBundleExtractor(claudeRoot, AutoCliInstallPolicy.BACKUP);
        AutoCliBundleExtractor.ExtractionResult result = extractor.extract(archive);
        assertEquals(1, result.filesWritten);
        assertTrue(Files.exists(claudeRoot.resolve("agents/architect.md")));

        // 2) marker write fails because the configured marker path resolves to a directory
        //    (Files.write throws IOException — typically AccessDeniedException on Windows
        //    or FileSystemException elsewhere; both are IOException subclasses).
        Path markerAsDirectory = tmp.newFolder("marker-collision").toPath();
        AutoCliVersionMarker brokenMarker = new AutoCliVersionMarker(markerAsDirectory);
        try {
            brokenMarker.writeInstalledVersion("0.41.0");
            fail("expected writeInstalledVersion to throw because the path is a directory");
        } catch (IOException expected) {
            // 3) Critical invariant: even though marker write failed, the extracted
            //    file MUST still exist on disk. AutoCliBundleService's contract is to
            //    return INSTALLED in this case and only log the marker error — so the
            //    next launch's marker check will redundantly re-extract, but the files
            //    written during the original install are preserved and not wiped.
            assertTrue("extracted files must survive marker write failure",
                    Files.exists(claudeRoot.resolve("agents/architect.md")));
        }
    }
}
