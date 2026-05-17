package com.github.claudecodegui.bundle;

import com.github.claudecodegui.util.PlatformUtils;
import com.intellij.ide.plugins.IdeaPluginDescriptor;
import com.intellij.ide.plugins.PluginManagerCore;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.extensions.PluginId;

import java.io.File;

/**
 * Locates the bundled {@code auto-cli.zip} archive shipped alongside the
 * plugin distribution.
 *
 * <p>At build time, {@code build.gradle} drops {@code auto-cli.zip},
 * {@code auto-cli.hash} and {@code auto-cli.version} into the plugin
 * installation directory (next to {@code lib/}). At runtime we resolve the
 * plugin descriptor via the platform API and look for the archive there.
 *
 * <p>If the archive cannot be located the bundle service degrades gracefully
 * (logs and skips) — this is the expected behavior in dev runs where
 * {@code packageAutoCli} hasn't executed yet.
 */
public final class AutoCliBundleLocator {

    private static final Logger LOG = Logger.getInstance(AutoCliBundleLocator.class);

    static final String ARCHIVE_NAME = "auto-cli.zip";
    static final String VERSION_FILE_NAME = "auto-cli.version";

    private AutoCliBundleLocator() {
    }

    public static File locateArchive() {
        File pluginDir = resolvePluginDir();
        if (pluginDir == null) {
            return null;
        }
        File archive = new File(pluginDir, ARCHIVE_NAME);
        if (!archive.exists()) {
            LOG.info("[AutoCliBundle] Archive not found in plugin dir: " + archive.getAbsolutePath());
            return null;
        }
        return archive;
    }

    public static File locateVersionFile() {
        File pluginDir = resolvePluginDir();
        if (pluginDir == null) {
            return null;
        }
        File versionFile = new File(pluginDir, VERSION_FILE_NAME);
        return versionFile.exists() ? versionFile : null;
    }

    private static File resolvePluginDir() {
        try {
            PluginId pluginId = PluginId.getId(PlatformUtils.getPluginId());
            IdeaPluginDescriptor descriptor = PluginManagerCore.getPlugin(pluginId);
            if (descriptor != null && descriptor.getPluginPath() != null) {
                return descriptor.getPluginPath().toFile();
            }
        } catch (Exception e) {
            LOG.warn("[AutoCliBundle] Could not resolve plugin descriptor: " + e.getMessage());
        }
        return null;
    }
}
